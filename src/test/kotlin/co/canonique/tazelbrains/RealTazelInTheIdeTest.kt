// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains

import co.canonique.tazelbrains.cli.TazelCli
import co.canonique.tazelbrains.cli.TazelCommand
import co.canonique.tazelbrains.cli.TazelExecutableLocator
import co.canonique.tazelbrains.model.SyncState
import co.canonique.tazelbrains.model.TazelSyncService
import co.canonique.tazelbrains.run.TazelLauncher
import co.canonique.tazelbrains.run.TazelRunConfiguration
import co.canonique.tazelbrains.settings.TazelApplicationSettings
import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.execution.process.ProcessEvent
import com.intellij.execution.process.ProcessListener
import com.intellij.execution.process.ProcessOutputTypes
import com.intellij.execution.runners.ExecutionEnvironmentBuilder
import com.intellij.execution.runners.ProgramRunner
import com.intellij.execution.testframework.sm.runner.ui.SMTRunnerConsoleView
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.Key

/** Sync, run and test through the IDE with the installed `tazel`. Not run when there is none. */
class RealTazelInTheIdeTest : TazelPlatformTestCase() {
    override fun shouldRunTest(): Boolean = TazelExecutableLocator(System.getenv())
        .locate("tazel", null, TazelExecutableLocator.defaultTazelPlaces()) is TazelExecutableLocator.Result.Found

    override fun setUp() {
        super.setUp()
        TazelApplicationSettings.getInstance().state.tazelPath = ""
        TazelCli.getInstance().extraEnvironment = mapOf("TAZEL_HOME" to createTempDirectory().path)
    }

    override fun tearDown() {
        try {
            TazelCli.getInstance().extraEnvironment = emptyMap()
        } catch (error: Throwable) {
            addSuppressedException(error)
        } finally {
            super.tearDown()
        }
    }

    private class Finished(val exitCode: Int, val stdout: String, val console: Any)

    private fun execute(command: TazelCommand, label: String): Finished {
        val configuration = TazelLauncher.settingsFor(project, command, label, moduleRoot)
            .configuration as TazelRunConfiguration
        val executor = DefaultRunExecutor.getRunExecutorInstance()
        val environment = ExecutionEnvironmentBuilder.create(executor, configuration).build()
        val result = configuration.getState(executor, environment)
            .execute(executor, ProgramRunner.findRunnerById("TazelProgramRunner")!!)!!
        Disposer.register(testRootDisposable, result.executionConsole)
        val stdout = StringBuffer()
        result.processHandler.addProcessListener(
            object : ProcessListener {
                override fun onTextAvailable(event: ProcessEvent, outputType: Key<*>) {
                    if (outputType == ProcessOutputTypes.STDOUT) stdout.append(event.text)
                }
            },
        )
        result.processHandler.startNotify()
        waitFor("tazel $command did not end") { result.processHandler.isProcessTerminated }
        return Finished(result.processHandler.exitCode!!, stdout.toString(), result.executionConsole)
    }

    fun testSyncsRunsAndTestsATinyModule() {
        write(
            "MODULE.csx",
            "using Canonique.Tazel.Dsl.Module.Prelude;\n" +
                "module = Module.Define(new() { Group = \"co.example\", Name = \"tiny\", Version = \"0.1.0\" });\n",
        )
        write(
            "BUILD.csx",
            "using Canonique.Tazel.Dsl.Build.Prelude;\n" +
                "CC.Executable(\"hello\", new() { Sources = [\"main.c\"] });\n" +
                "CC.Test(\"good_test\", new() { Sources = [\"good.c\"] });\n",
        )
        write("main.c", "#include <stdio.h>\nint main(void) { puts(\"hi\"); return 3; }\n")
        write("good.c", "int main(void) { return 0; }\n")

        val job = TazelSyncService.getInstance(project).requestSync("test")
        waitFor("sync did not finish") { job.isCompleted }
        val state = TazelSyncService.getInstance(project).state.value
        assertTrue(state.toString(), state is SyncState.Synced && state.warning == null)

        val run = execute(TazelCommand.RUN, "//:hello")
        assertEquals(3, run.exitCode)
        assertTrue(run.stdout, run.stdout.endsWith("hi\n"))

        val test = execute(TazelCommand.TEST, "//:good_test")
        assertEquals(0, test.exitCode)
        val root = (test.console as SMTRunnerConsoleView).resultsViewer.testsRootNode
        waitFor("the test did not arrive") { root.allTests.any { it.name == "good_test" && it.isPassed } }
    }
}
