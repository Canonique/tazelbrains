// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.cli

import co.canonique.tazelbrains.TazelBundle
import co.canonique.tazelbrains.TazelTrust
import co.canonique.tazelbrains.protocol.JsonlParser
import co.canonique.tazelbrains.protocol.TazelMessage
import co.canonique.tazelbrains.settings.TazelApplicationSettings
import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.project.Project
import com.intellij.util.EnvironmentUtil
import com.intellij.util.concurrency.AppExecutorUtil
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.annotations.TestOnly
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.seconds

/** The outcome of a finished `tazel` command. */
data class TazelResult(val exitCode: Int, val messages: List<TazelMessage>, val stderr: String) {
    /** Whether Tazel exited with 0. */
    val succeeded: Boolean get() = exitCode == 0

    /** The `error` messages, in order. */
    val errors: List<TazelMessage.Error> get() = messages.filterIsInstance<TazelMessage.Error>()

    /** The text of every `output` message, one per line. */
    val outputLines: List<String> get() = messages.filterIsInstance<TazelMessage.Output>().map { it.text }
}

/** There is no `tazel` the plugin can run: not found, not startable, or older than [TazelVersion.MINIMUM]. */
class TazelUnavailableException(message: String) : Exception(message)

/** Runs `tazel` and reads its JSONL messages. Commands are argument lists and never pass through a shell. */
@Service(Service.Level.APP)
class TazelCli {
    private data class Binary(val path: Path, val modified: Long, val size: Long)

    private val versions = ConcurrentHashMap<Binary, TazelVersion>()

    /** Variables a test sets for the processes, such as a `TAZEL_HOME` of its own. */
    @set:TestOnly
    var extraEnvironment: Map<String, String> = emptyMap()

    /** The `tazel` the settings name or the locator finds; [TazelUnavailableException] when there is none. */
    fun locate(): Path {
        val configured = TazelApplicationSettings.getInstance().state.tazelPath
        val locator = TazelExecutableLocator(EnvironmentUtil.getEnvironmentMap())
        return when (val result = locator.locate("tazel", configured, TazelExecutableLocator.defaultTazelPlaces())) {
            is TazelExecutableLocator.Result.Found -> result.path

            is TazelExecutableLocator.Result.BadConfiguredPath -> throw TazelUnavailableException(
                TazelBundle.message("tazel.bad.path", result.path, reasonText(result.reason)),
            )

            is TazelExecutableLocator.Result.NotFound ->
                throw TazelUnavailableException(TazelBundle.message("tazel.not.found"))
        }
    }

    /** The version of [executable], asked once per file. */
    suspend fun version(executable: Path): TazelVersion {
        val binary = withContext(Dispatchers.IO) {
            try {
                Binary(executable, Files.getLastModifiedTime(executable).toMillis(), Files.size(executable))
            } catch (error: IOException) {
                throw TazelUnavailableException(TazelBundle.message("tazel.cannot.start", executable, error.toString()))
            }
        }
        versions[binary]?.let { return it }

        // `version` reads no project file; it is run outside any project.
        val home = Path.of(System.getProperty("user.home"))
        val result = withTimeoutOrNull(VERSION_TIMEOUT) {
            execute(commandLine(executable, TazelInvocation.version(), home))
        }
        val version = result?.let { TazelVersion.fromMessages(it.messages) }
            ?: throw TazelUnavailableException(TazelBundle.message("tazel.no.version", executable))
        versions[binary] = version
        return version
    }

    /** [locate], refusing a Tazel older than [TazelVersion.MINIMUM]. */
    suspend fun executable(): Path {
        val path = withContext(Dispatchers.IO) { locate() }
        val version = version(path)
        if (version < TazelVersion.MINIMUM) {
            throw TazelUnavailableException(
                TazelBundle.message("tazel.too.old", version, path, TazelVersion.MINIMUM),
            )
        }
        return path
    }

    /** The command line for [invocation] in [workingDirectory], with the user's shell environment. */
    fun commandLine(executable: Path, invocation: TazelInvocation, workingDirectory: Path): GeneralCommandLine =
        GeneralCommandLine(listOf(executable.toString()) + invocation.toArguments())
            .withWorkingDirectory(workingDirectory)
            .withParentEnvironmentType(GeneralCommandLine.ParentEnvironmentType.CONSOLE)
            .withEnvironment(extraEnvironment)
            .withCharset(StandardCharsets.UTF_8)

    /**
     * Runs [invocation] on the module at [moduleRoot] to its end; see [execute]. Nothing runs unless [project] is
     * trusted for it ([TazelTrust]): commands run the module's project files.
     */
    suspend fun run(
        project: Project,
        invocation: TazelInvocation,
        moduleRoot: Path,
        keepMessages: Boolean = true,
        onStderr: (String) -> Unit = {},
        onMessage: (TazelMessage) -> Unit = {},
    ): TazelResult {
        TazelTrust.requireTrusted(project, moduleRoot)
        return execute(commandLine(executable(), invocation, moduleRoot), keepMessages, onStderr, onMessage)
    }

    private fun reasonText(reason: TazelExecutableLocator.Reason): String = when (reason) {
        TazelExecutableLocator.Reason.INVALID -> TazelBundle.message("tazel.path.invalid")
        TazelExecutableLocator.Reason.NOT_ABSOLUTE -> TazelBundle.message("tazel.path.not.absolute")
        TazelExecutableLocator.Reason.MISSING -> TazelBundle.message("tazel.path.missing")
        TazelExecutableLocator.Reason.NOT_EXECUTABLE -> TazelBundle.message("tazel.path.not.executable")
        TazelExecutableLocator.Reason.NOT_A_PROGRAM -> TazelBundle.message("tazel.path.not.program")
    }

    companion object {
        fun getInstance(): TazelCli = service()

        /** How long a process gets to exit after its output closed. */
        private const val EXIT_WAIT_SECONDS = 10L

        /** How long a cancelled process gets to end before it is killed. */
        private const val KILL_AFTER_SECONDS = 3L

        private val VERSION_TIMEOUT = 30.seconds

        /** The most stderr kept and passed on: what is beyond is dropped while the pipe keeps being drained. */
        private const val MAX_STDERR_CHARS = 1024 * 1024

        /** The most output kept as messages; a command that prints more fails. */
        const val MAX_KEPT_CHARS = 64L * 1024 * 1024

        /**
         * Runs [commandLine], reading stdout as JSONL; [onMessage] hears each message and [onStderr] each piece of
         * stderr as it comes, on background threads. The messages are returned only with [keepMessages]. Cancelling the
         * calling coroutine ends the process and what it started.
         */
        suspend fun execute(
            commandLine: GeneralCommandLine,
            keepMessages: Boolean = true,
            onStderr: (String) -> Unit = {},
            onMessage: (TazelMessage) -> Unit = {},
        ): TazelResult = withContext(Dispatchers.IO) {
            val process = try {
                commandLine.createProcess()
            } catch (error: ExecutionException) {
                throw TazelUnavailableException(
                    TazelBundle.message("tazel.cannot.start", commandLine.exePath, error.message.orEmpty()),
                )
            }
            val finished = AtomicBoolean(false)
            try {
                coroutineScope {
                    // A blocked pipe read does not answer to interruption: cancellation ends the process tree
                    // instead, which closes the pipes and ends the reads.
                    val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            awaitCancellation()
                        } finally {
                            if (!finished.get()) destroyTree(process)
                        }
                    }
                    process.outputStream.close()
                    val stderr = async { readBounded(process.errorStream, onStderr) }
                    val messages = ArrayList<TazelMessage>()
                    var kept = 0L
                    runInterruptible {
                        InputStreamReader(process.inputStream, StandardCharsets.UTF_8).use { reader ->
                            readLines(reader) { line ->
                                val message = JsonlParser.parseLine(line)
                                if (keepMessages) {
                                    kept += line.length
                                    check(kept <= MAX_KEPT_CHARS) { TazelBundle.message("tazel.too.much.output") }
                                    messages += message
                                }
                                onMessage(message)
                            }
                        }
                    }
                    val exited = runInterruptible { process.waitFor(EXIT_WAIT_SECONDS, TimeUnit.SECONDS) }
                    if (!exited) {
                        thisLogger().warn("tazel did not exit after closing its output")
                        destroyTree(process)
                    }
                    val result = TazelResult(if (exited) process.exitValue() else -1, messages, stderr.await())
                    finished.set(true)
                    watcher.cancel()
                    result
                }
            } finally {
                if (!finished.get()) destroyTree(process)
            }
        }

        private fun destroyTree(process: Process) {
            // Listed before the parent ends: afterwards its children are no longer its descendants.
            val tree = process.toHandle().descendants().toList() + process.toHandle()
            tree.forEach(ProcessHandle::destroy)
            AppExecutorUtil.getAppScheduledExecutorService().schedule(
                { tree.filter(ProcessHandle::isAlive).forEach(ProcessHandle::destroyForcibly) },
                KILL_AFTER_SECONDS,
                TimeUnit.SECONDS,
            )
        }

        /** Reads lines of at most [JsonlParser.MAX_LINE_CHARS]; a longer line fails the command, as it should. */
        internal fun readLines(reader: Reader, onLine: (String) -> Unit) {
            val line = StringBuilder()
            val buffer = CharArray(8192)
            while (true) {
                val count = reader.read(buffer)
                if (count < 0) break
                for (index in 0 until count) {
                    val c = buffer[index]
                    if (c == '\n') {
                        if (line.isNotEmpty() && line[line.length - 1] == '\r') line.setLength(line.length - 1)
                        onLine(line.toString())
                        line.setLength(0)
                    } else {
                        check(line.length < JsonlParser.MAX_LINE_CHARS) {
                            "a line of Tazel's output is longer than ${JsonlParser.MAX_LINE_CHARS} characters"
                        }
                        line.append(c)
                    }
                }
            }
            if (line.isNotEmpty()) onLine(line.toString())
        }

        private fun readBounded(stream: InputStream, onText: (String) -> Unit): String {
            val kept = StringBuilder()
            var dropped = false
            InputStreamReader(stream, StandardCharsets.UTF_8).use { reader ->
                val buffer = CharArray(8192)
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    val room = minOf(MAX_STDERR_CHARS - kept.length, count)
                    if (room > 0) {
                        kept.appendRange(buffer, 0, room)
                        onText(String(buffer, 0, room))
                    }
                    if (count > room) dropped = true
                }
            }
            if (dropped) kept.append("\n[stderr truncated]")
            return kept.toString()
        }
    }
}
