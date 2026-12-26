// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.run

import co.canonique.tazelbrains.TazelBundle
import co.canonique.tazelbrains.cli.TazelCommand
import co.canonique.tazelbrains.cli.TazelInvocation
import co.canonique.tazelbrains.protocol.Label
import co.canonique.tazelbrains.settings.TazelProjectSettings
import com.intellij.execution.ExecutionException
import com.intellij.execution.Executor
import com.intellij.execution.configurations.ConfigurationFactory
import com.intellij.execution.configurations.LocatableConfigurationBase
import com.intellij.execution.configurations.LocatableRunConfigurationOptions
import com.intellij.execution.configurations.RunConfiguration
import com.intellij.execution.configurations.RunProfileState
import com.intellij.execution.configurations.RuntimeConfigurationError
import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.openapi.options.SettingsEditor
import com.intellij.openapi.project.Project
import com.intellij.util.execution.ParametersListUtil

/** What a Tazel run configuration stores. */
class TazelRunConfigurationOptions : LocatableRunConfigurationOptions() {
    var command by string(TazelCommand.BUILD.word)

    /** The labels or patterns, separated by spaces. */
    var targets by string("")
    var mode by string("")
    var platform by string("")
    var extraArguments by string("")

    /** The arguments of the program, for `run`. */
    var programArguments by string("")

    /** The module root; empty means the module of the project. */
    var moduleDirectory by string("")
}

/** `tazel build`, `test`, `run` or `coverage` of labels, in a mode and for a platform. */
class TazelRunConfiguration(project: Project, factory: ConfigurationFactory, name: String) :
    LocatableConfigurationBase<TazelRunConfigurationOptions>(project, factory, name) {

    public override fun getOptions(): TazelRunConfigurationOptions = super.getOptions() as TazelRunConfigurationOptions

    var command: TazelCommand
        get() = TazelCommand.of(options.command)
        set(value) {
            options.command = value.word
        }

    val targets: List<String> get() = ParametersListUtil.parse(options.targets.orEmpty())

    val mode: String? get() = options.mode?.trim()?.ifEmpty { null }

    val platform: String? get() = options.platform?.trim()?.ifEmpty { null }

    /** The extra arguments of the project settings and of this configuration. */
    val extraArguments: List<String>
        get() = ParametersListUtil.parse(TazelProjectSettings.getInstance(project).state.extraArguments.orEmpty()) +
            ParametersListUtil.parse(options.extraArguments.orEmpty())

    val programArguments: List<String> get() = ParametersListUtil.parse(options.programArguments.orEmpty())

    /** What is wrong with the configuration, or null. Reads no file. */
    fun problem(): String? {
        val targets = targets
        val platform = platform
        val mode = mode
        val forbidden = extraArguments.firstOrNull(TazelInvocation::isForbiddenExtraArgument)
        return when {
            targets.isEmpty() -> TazelBundle.message("run.error.no.label")

            targets.any { !Label.isSafeTargetArgument(it) } -> TazelBundle.message("run.error.option.label")

            command == TazelCommand.RUN && (targets.size != 1 || "..." in targets[0]) ->
                TazelBundle.message("run.error.one.label")

            mode != null && mode !in TazelInvocation.MODES -> TazelBundle.message("run.error.mode", mode)

            platform != null && !TazelInvocation.isPlatform(platform) ->
                TazelBundle.message("run.error.platform", platform)

            forbidden != null -> TazelBundle.message("run.error.argument", forbidden)

            else -> null
        }
    }

    override fun checkConfiguration() {
        problem()?.let { throw RuntimeConfigurationError(it) }
    }

    override fun suggestedName(): String? = options.targets?.trim()?.ifEmpty { null }?.let { "${command.word} $it" }

    override fun getConfigurationEditor(): SettingsEditor<out RunConfiguration> = TazelRunConfigurationEditor()

    override fun getState(executor: Executor, environment: ExecutionEnvironment): RunProfileState {
        problem()?.let { throw ExecutionException(it) }
        return TazelRunState(this)
    }
}
