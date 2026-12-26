// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.run

import co.canonique.tazelbrains.TazelBundle
import co.canonique.tazelbrains.TazelProjectScope
import com.intellij.execution.DefaultExecutionResult
import com.intellij.execution.ExecutionException
import com.intellij.execution.ExecutionResult
import com.intellij.execution.Executor
import com.intellij.execution.configurations.RunProfile
import com.intellij.execution.configurations.RunProfileState
import com.intellij.execution.configurations.RunnerSettings
import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.execution.filters.TextConsoleBuilderFactory
import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.execution.runners.GenericProgramRunner
import com.intellij.execution.runners.ProgramRunner
import com.intellij.execution.runners.RunContentBuilder
import com.intellij.execution.testframework.sm.SMTestRunnerConnectionUtil
import com.intellij.execution.ui.RunContentDescriptor
import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.fileEditor.FileDocumentManager

/** One execution of a [TazelRunConfiguration]: a process handler over Tazel and the console that shows it. */
class TazelRunState(private val configuration: TazelRunConfiguration) : RunProfileState {
    override fun execute(executor: Executor, runner: ProgramRunner<*>): ExecutionResult {
        val project = configuration.project
        // Said at once here; TazelCli checks again, the module's directory included.
        if (!TrustedProjects.isProjectTrusted(project)) {
            throw ExecutionException(TazelBundle.message("tazel.untrusted"))
        }
        val plan = TazelRunPlan.of(configuration)
        val handler = TazelProcessHandler(project, plan, TazelProjectScope.getInstance(project).scope)
        val console = if (plan.command.runsTests) {
            val properties = TazelTestConsoleProperties(configuration, executor)
            SMTestRunnerConnectionUtil.createAndAttachConsole(TazelTestConsoleProperties.FRAMEWORK, handler, properties)
        } else {
            TextConsoleBuilderFactory.getInstance().createBuilder(project).console.also { it.attachToProcess(handler) }
        }
        console.addMessageFilter(TazelConsoleFilter(project) { handler.moduleRoot })
        return DefaultExecutionResult(console, handler)
    }
}

/** Runs Tazel run configurations with the Run executor; there is no debugger for them. */
class TazelProgramRunner : GenericProgramRunner<RunnerSettings>() {
    override fun getRunnerId(): String = "TazelProgramRunner"

    override fun canRun(executorId: String, profile: RunProfile): Boolean =
        executorId == DefaultRunExecutor.EXECUTOR_ID && profile is TazelRunConfiguration

    override fun doExecute(state: RunProfileState, environment: ExecutionEnvironment): RunContentDescriptor? {
        // Tazel reads the files on disk, not what the editor holds.
        FileDocumentManager.getInstance().saveAllDocuments()
        val result = state.execute(environment.executor, this) ?: return null
        return RunContentBuilder(result, environment).showRunContent(environment.contentToReuse)
    }
}
