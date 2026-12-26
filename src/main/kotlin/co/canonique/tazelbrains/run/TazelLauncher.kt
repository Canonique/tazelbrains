// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.run

import co.canonique.tazelbrains.cli.TazelCommand
import co.canonique.tazelbrains.model.TazelModuleRoot
import co.canonique.tazelbrains.model.TazelSyncService
import com.intellij.execution.ProgramRunnerUtil
import com.intellij.execution.RunManager
import com.intellij.execution.RunnerAndConfigurationSettings
import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.openapi.project.Project
import java.nio.file.Path

/** Runs a command on one label from the tool window, as a temporary run configuration the user can keep. */
object TazelLauncher {
    fun launch(project: Project, command: TazelCommand, label: String, moduleRoot: Path) {
        val settings = settingsFor(project, command, label, moduleRoot)
        val manager = RunManager.getInstance(project)
        manager.selectedConfiguration = settings
        ProgramRunnerUtil.executeConfiguration(settings, DefaultRunExecutor.getRunExecutorInstance())
    }

    /** The configuration for [command] on [label]: the one there is, else a new temporary one. */
    fun settingsFor(
        project: Project,
        command: TazelCommand,
        label: String,
        moduleRoot: Path,
    ): RunnerAndConfigurationSettings {
        val manager = RunManager.getInstance(project)
        val directory = moduleDirectoryOption(project, moduleRoot)
        val existing = manager.getConfigurationSettingsList(TazelRunConfigurationType.getInstance())
            .firstOrNull { settings ->
                val configuration = settings.configuration as TazelRunConfiguration
                configuration.command == command && configuration.targets == listOf(label) &&
                    configuration.options.moduleDirectory.orEmpty() == directory
            }
        if (existing != null) return existing

        val type = TazelRunConfigurationType.getInstance()
        val settings = manager.createConfiguration("${command.word} $label", type)
        configure(settings.configuration as TazelRunConfiguration, command, label, directory)
        manager.setTemporaryConfiguration(settings)
        return settings
    }

    /** Fills [configuration] in; also used for configurations made from the editor. */
    fun configure(configuration: TazelRunConfiguration, command: TazelCommand, label: String, directory: String) {
        configuration.command = command
        configuration.options.targets = label
        configuration.options.moduleDirectory = directory
        configuration.setGeneratedName()
    }

    /**
     * What a configuration stores for [moduleRoot]: nothing for the project's own module. The synced model names it
     * without reading the file system, which matters for [launch], on the event thread.
     */
    fun moduleDirectoryOption(project: Project, moduleRoot: Path): String {
        val synced = TazelSyncService.getInstance(project).workspace?.moduleRoot
        return if (moduleRoot == synced || moduleRoot == TazelModuleRoot.find(project)) "" else moduleRoot.toString()
    }
}
