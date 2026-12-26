// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.run

import co.canonique.tazelbrains.TazelBundle
import co.canonique.tazelbrains.cli.TazelCommand
import com.intellij.openapi.options.SettingsEditor
import com.intellij.openapi.ui.ComboBox
import com.intellij.ui.RawCommandLineEditor
import com.intellij.ui.components.JBTextField
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.panel
import javax.swing.DefaultComboBoxModel
import javax.swing.JComponent

/** The form of a Tazel run configuration. */
class TazelRunConfigurationEditor : SettingsEditor<TazelRunConfiguration>() {
    internal val command = ComboBox(DefaultComboBoxModel(TazelCommand.entries.map { it.word }.toTypedArray()))
    internal val targets = JBTextField()
    internal val mode = ComboBox(DefaultComboBoxModel(arrayOf("", "debug", "release")))
    internal val platform = JBTextField()
    internal val extraArguments = RawCommandLineEditor()
    internal val programArguments = RawCommandLineEditor()
    internal val moduleDirectory = JBTextField()

    override fun resetEditorFrom(configuration: TazelRunConfiguration) {
        val options = configuration.options
        command.selectedItem = configuration.command.word
        targets.text = options.targets.orEmpty()
        mode.selectedItem = options.mode.orEmpty()
        platform.text = options.platform.orEmpty()
        extraArguments.text = options.extraArguments.orEmpty()
        programArguments.text = options.programArguments.orEmpty()
        moduleDirectory.text = options.moduleDirectory.orEmpty()
    }

    override fun applyEditorTo(configuration: TazelRunConfiguration) {
        val options = configuration.options
        options.command = command.selectedItem as String
        options.targets = targets.text.trim()
        options.mode = mode.selectedItem as String
        options.platform = platform.text.trim()
        options.extraArguments = extraArguments.text
        options.programArguments = programArguments.text
        options.moduleDirectory = moduleDirectory.text.trim()
    }

    override fun createEditor(): JComponent = panel {
        row(TazelBundle.message("run.editor.command")) { cell(command) }
        row(TazelBundle.message("run.editor.targets")) {
            cell(targets).align(AlignX.FILL).comment(TazelBundle.message("run.editor.targets.comment"))
        }
        row(TazelBundle.message("run.editor.mode")) { cell(mode) }
        row(TazelBundle.message("run.editor.platform")) {
            cell(platform).align(AlignX.FILL).comment(TazelBundle.message("run.editor.platform.comment"))
        }
        row(TazelBundle.message("run.editor.extra")) { cell(extraArguments).align(AlignX.FILL) }
        row(TazelBundle.message("run.editor.program")) {
            cell(programArguments).align(AlignX.FILL).comment(TazelBundle.message("run.editor.program.comment"))
        }
        row(TazelBundle.message("run.editor.directory")) {
            cell(moduleDirectory).align(AlignX.FILL).comment(TazelBundle.message("run.editor.directory.comment"))
        }
    }
}
