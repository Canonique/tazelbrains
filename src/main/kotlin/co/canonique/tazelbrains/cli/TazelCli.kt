// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.cli

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.thisLogger
import co.canonique.tazelbrains.protocol.JsonlParser
import co.canonique.tazelbrains.protocol.TazelMessage
import co.canonique.tazelbrains.settings.TazelApplicationSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** The outcome of a finished `tazel` command. */
data class TazelResult(
    val exitCode: Int,
    val messages: List<TazelMessage>,
    val stderr: String,
) {
    /** Whether Tazel exited with 0. */
    val succeeded: Boolean get() = exitCode == 0

    /** The `error` messages, in order. */
    val errors: List<TazelMessage.Error> get() = messages.filterIsInstance<TazelMessage.Error>()

    /** The text of every `output` message, one per line. */
    val outputLines: List<String> get() = messages.filterIsInstance<TazelMessage.Output>().map { it.text }
}

/** Tazel could not be started at all (not found, not executable). */
class TazelNotFoundException(message: String) : Exception(message)

/**
 * Runs `tazel` and reads its JSONL messages. An application service so tests can put a fake in its place
 * (`ServiceContainerUtil.replaceService`) and run sync without a real Tazel.
 */
@Service(Service.Level.APP)
open class TazelCli {
    /** The `tazel` the settings name or the locator finds; [TazelNotFoundException] when there is none. */
    open fun executable(): Path {
        val configured = TazelApplicationSettings.getInstance().state.tazelPath
        return when (val result = ExecutableLocator().locate("tazel", configured, ExecutableLocator.defaultTazelPlaces())) {
            is ExecutableLocator.Result.Found -> result.path
            is ExecutableLocator.Result.BadConfiguredPath ->
                throw TazelNotFoundException("the configured Tazel executable '${result.path}' is ${result.reason}")
            is ExecutableLocator.Result.NotFound ->
                throw TazelNotFoundException("tazel is not on PATH; install it or set its path in Settings | Tools | Tazel")
        }
    }

    /** The command line for [invocation] in [workingDirectory], with the user's environment and `TAZEL_DAEMON`. */
    open fun commandLine(invocation: TazelInvocation, workingDirectory: Path): GeneralCommandLine =
        GeneralCommandLine(listOf(executable().toString()) + invocation.toArguments())
            .withWorkingDirectory(workingDirectory)
            .withParentEnvironmentType(GeneralCommandLine.ParentEnvironmentType.CONSOLE)
            .withCharset(StandardCharsets.UTF_8)
            .withEnvironment("TAZEL_DAEMON", TazelApplicationSettings.getInstance().state.daemonMode.environmentValue)

    /**
     * Runs [invocation] to its end and returns its messages; [onMessage] hears each as it comes (on a background
     * thread). Cancelling the calling coroutine destroys the process.
     */
    open suspend fun run(
        invocation: TazelInvocation,
        workingDirectory: Path,
        onMessage: (TazelMessage) -> Unit = {},
    ): TazelResult = execute(commandLine(invocation, workingDirectory), onMessage)

    companion object {
        fun getInstance(): TazelCli = service()

        /** How long a process gets to exit after its output closed or after it was cancelled. */
        private const val EXIT_WAIT_SECONDS = 10L

        /** The most stderr kept: what is beyond is dropped, marked, while the pipe keeps being drained. */
        private const val MAX_STDERR_CHARS = 1024 * 1024

        /** Runs [commandLine], reading stdout as JSONL. Separate from settings so tests can call it on any program. */
        suspend fun execute(commandLine: GeneralCommandLine, onMessage: (TazelMessage) -> Unit): TazelResult =
            withContext(Dispatchers.IO) {
                val process = try {
                    commandLine.createProcess()
                } catch (error: com.intellij.execution.ExecutionException) {
                    throw TazelNotFoundException(error.message ?: "tazel could not be started")
                }
                val finished = AtomicBoolean(false)
                try {
                    coroutineScope {
                        // A blocked pipe read does not answer to interruption: cancellation destroys the process
                        // tree instead, which closes the pipes and ends the reads.
                        val watcher = launch {
                            try {
                                awaitCancellation()
                            } finally {
                                if (!finished.get()) destroyTree(process)
                            }
                        }
                        process.outputStream.close()
                        val stderr = async { readBounded(process.errorStream) }
                        val messages = ArrayList<TazelMessage>()
                        runInterruptible {
                            BufferedReader(InputStreamReader(process.inputStream, StandardCharsets.UTF_8)).use { reader ->
                                readLines(reader) { line ->
                                    val message = JsonlParser.parseLine(line)
                                    messages += message
                                    onMessage(message)
                                }
                            }
                        }
                        val exited = runInterruptible { process.waitFor(EXIT_WAIT_SECONDS, TimeUnit.SECONDS) }
                        if (!exited) {
                            thisLogger().warn("tazel did not exit after closing its output: ${commandLine.commandLineString}")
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
            process.toHandle().descendants().forEach { it.destroy() }
            process.destroy()
        }

        /** Reads lines of at most [JsonlParser.MAX_LINE_CHARS]; a longer line fails the command, as it should. */
        internal fun readLines(reader: BufferedReader, onLine: (String) -> Unit) {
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
                        if (line.length >= JsonlParser.MAX_LINE_CHARS) {
                            throw IllegalStateException("a line of Tazel's output is longer than ${JsonlParser.MAX_LINE_CHARS} characters")
                        }
                        line.append(c)
                    }
                }
            }
            if (line.isNotEmpty()) onLine(line.toString())
        }

        private fun readBounded(stream: InputStream): String {
            val kept = StringBuilder()
            var dropped = false
            InputStreamReader(stream, StandardCharsets.UTF_8).use { reader ->
                val buffer = CharArray(8192)
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    val room = MAX_STDERR_CHARS - kept.length
                    if (room > 0) kept.appendRange(buffer, 0, minOf(room, count))
                    if (count > room) dropped = true
                }
            }
            if (dropped) kept.append("\n[stderr truncated]")
            return kept.toString()
        }
    }
}
