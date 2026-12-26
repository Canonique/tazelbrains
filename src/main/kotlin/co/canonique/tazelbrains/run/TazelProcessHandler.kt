// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.run

import co.canonique.tazelbrains.TazelBundle
import co.canonique.tazelbrains.TazelTrust
import co.canonique.tazelbrains.TazelUntrustedException
import co.canonique.tazelbrains.build.TazelBuildReport
import co.canonique.tazelbrains.cli.TazelCli
import co.canonique.tazelbrains.cli.TazelInvocation
import co.canonique.tazelbrains.cli.TazelUnavailableException
import co.canonique.tazelbrains.model.TazelModuleRoot
import co.canonique.tazelbrains.protocol.MessageRenderer
import co.canonique.tazelbrains.protocol.TazelMessage
import com.intellij.build.BuildViewManager
import com.intellij.execution.ExecutionException
import com.intellij.execution.process.KillableColoredProcessHandler
import com.intellij.execution.process.ProcessEvent
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.process.ProcessListener
import com.intellij.execution.process.ProcessOutputTypes
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds

/**
 * The "process" of a Tazel run configuration: it runs the commands of its [plan] one after the other, prints their
 * messages as text (and test results as the service messages the test view reads), and reports builds to the Build
 * tool window. Stopping it ends the running command and what that started.
 */
class TazelProcessHandler(
    private val project: Project,
    private val plan: TazelRunPlan,
    private val scope: CoroutineScope,
) : ProcessHandler() {
    private val terminated = AtomicBoolean(false)
    private val exitCode = AtomicInteger(EXIT_CANCELLED)
    private val input = ForwardingOutputStream()
    private val tests = if (plan.command.runsTests) TazelTestEvents() else null

    @Volatile
    private var job: Job? = null

    /** The module root, once it is known. */
    @Volatile
    var moduleRoot: Path? = null
        private set

    override fun startNotify() {
        super.startNotify()
        val started = scope.launch(Dispatchers.IO) {
            try {
                exitCode.set(execute())
            } catch (error: CancellationException) {
                throw error
            } catch (error: TazelUnavailableException) {
                fail(error.message)
            } catch (error: TazelUntrustedException) {
                fail(error.message)
            } catch (error: ExecutionException) {
                fail(error.message)
            } catch (error: IOException) {
                fail(error.toString())
            } catch (error: IllegalStateException) {
                fail(error.message)
            }
        }
        job = started
        // Called also when the command is stopped before its first line.
        started.invokeOnCompletion { terminate() }
    }

    private suspend fun execute(): Int {
        val root = findRoot() ?: run {
            fail(TazelBundle.message("run.error.no.module"))
            return exitCode.get()
        }
        moduleRoot = root
        val exit = structured(plan.structured, root)
        val program = plan.program
        return if (exit == 0 && program != null) runProgram(program, root) else exit
    }

    private fun findRoot(): Path? = if (plan.moduleDirectory.isBlank()) {
        TazelModuleRoot.find(project)
    } else {
        project.basePath
            ?.let { TazelModuleRoot.fileAt(Path.of(it), plan.moduleDirectory) }
            ?.takeIf { Files.isRegularFile(it.resolve(TazelModuleRoot.MODULE_FILE)) }
    }

    private suspend fun structured(invocation: TazelInvocation, root: Path): Int {
        // Trust is checked before the Build view hears of anything.
        TazelTrust.requireTrusted(project, root)
        val report = TazelBuildReport(BuildViewManager.createBuildProgress(project), root, plan.title).start()
        report.command(invocation)
        print("> tazel ${invocation.toArguments().joinToString(" ")}\n", ProcessOutputTypes.SYSTEM)
        var testsRan = false
        try {
            val result = TazelCli.getInstance().run(
                project,
                invocation,
                root,
                keepMessages = false,
                onStderr = {
                    report.output(it, error = true)
                    print(it, ProcessOutputTypes.STDERR)
                },
            ) { message ->
                if (message is TazelMessage.TestSummary) testsRan = true
                report.message(message)
                show(message)
            }
            tests?.finish()?.forEach(::serviceMessage)
            // Exit 1 with a test summary is a build that worked and a test that failed.
            if (result.succeeded || testsRan) {
                report.succeed()
            } else {
                report.fail(TazelBundle.message("tazel.exit.code", result.exitCode))
            }
            return result.exitCode
        } catch (error: CancellationException) {
            report.cancel()
            throw error
        } catch (error: Exception) {
            report.fail(error.message ?: error.toString())
            throw error
        }
    }

    private fun show(message: TazelMessage) {
        tests?.convert(message)?.forEach(::serviceMessage)
        val type = when (message) {
            is TazelMessage.Error, is TazelMessage.ActionFailed, is TazelMessage.Diagnostic -> ProcessOutputTypes.STDERR

            // The test view shows these from the service messages.
            is TazelMessage.TestLog -> if (tests != null) return else ProcessOutputTypes.STDOUT

            else -> ProcessOutputTypes.STDOUT
        }
        print(MessageRenderer.render(message), type)
    }

    /** `tazel run` after a successful build: the program's own output and input, unchanged. */
    private suspend fun runProgram(invocation: TazelInvocation, root: Path): Int {
        TazelTrust.requireTrusted(project, root)
        val cli = TazelCli.getInstance()
        val commandLine = cli.commandLine(cli.executable(), invocation, root)
        print("> tazel ${invocation.toArguments().joinToString(" ")}\n", ProcessOutputTypes.SYSTEM)
        val process = KillableColoredProcessHandler(commandLine)
        val exit = CompletableDeferred<Int>()
        process.addProcessListener(
            object : ProcessListener {
                override fun onTextAvailable(event: ProcessEvent, outputType: Key<*>) {
                    // The handler's own lines (the command line, the exit code) are not the program's.
                    if (outputType != ProcessOutputTypes.SYSTEM) notifyTextAvailable(event.text, outputType)
                }

                override fun processTerminated(event: ProcessEvent) {
                    exit.complete(event.exitCode)
                }
            },
        )
        input.target = process.processInput
        process.startNotify()
        try {
            return exit.await()
        } finally {
            input.target = null
            if (!process.isProcessTerminated) stop(process, exit)
        }
    }

    // First as Ctrl+C would, then for good.
    private suspend fun stop(process: KillableColoredProcessHandler, exit: CompletableDeferred<Int>) {
        withContext(NonCancellable) {
            process.destroyProcess()
            if (withTimeoutOrNull(KILL_AFTER) { exit.await() } == null) process.killProcess()
        }
    }

    private fun serviceMessage(line: String) {
        notifyTextAvailable(line + "\n", ProcessOutputTypes.STDOUT)
    }

    // What a project or a program prints must not pass for the plugin's own service messages.
    private fun print(text: String, type: Key<*>) {
        notifyTextAvailable(if (tests != null) TazelTestEvents.defuse(text) else text, type)
    }

    private fun fail(message: String?) {
        exitCode.set(1)
        print((message ?: TazelBundle.message("run.error.unknown")) + "\n", ProcessOutputTypes.STDERR)
    }

    private fun terminate() {
        if (terminated.compareAndSet(false, true)) notifyProcessTerminated(exitCode.get())
    }

    override fun destroyProcessImpl() {
        val running = job
        if (running == null) terminate() else running.cancel()
    }

    // A command cannot be left behind without its handler, so detaching stops it too.
    override fun detachProcessImpl() {
        job?.cancel()
        notifyProcessDetached()
    }

    override fun detachIsDefault(): Boolean = false

    override fun getProcessInput(): OutputStream = input

    /** Writes to the input of the program while one runs; what is typed otherwise is dropped. */
    private class ForwardingOutputStream : OutputStream() {
        @Volatile
        var target: OutputStream? = null

        override fun write(b: Int) {
            target?.write(b)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            target?.write(b, off, len)
        }

        override fun flush() {
            target?.flush()
        }

        override fun close() {
            target?.close()
        }
    }

    private companion object {
        const val EXIT_CANCELLED = 130
        val KILL_AFTER = 5.seconds
    }
}
