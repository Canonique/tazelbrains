// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.settings

import co.canonique.tazelbrains.TazelBundle
import co.canonique.tazelbrains.TazelProjectScope
import co.canonique.tazelbrains.cli.TazelCli
import co.canonique.tazelbrains.cli.TazelInvocation
import co.canonique.tazelbrains.cli.TazelUnavailableException
import co.canonique.tazelbrains.model.TazelSyncService
import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.application.EDT
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.asContextElement
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.BoundSearchableConfigurable
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogPanel
import com.intellij.ui.components.JBLabel
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.bindItem
import com.intellij.ui.dsl.builder.bindSelected
import com.intellij.ui.dsl.builder.bindText
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.dsl.listCellRenderer.textListCellRenderer
import com.intellij.util.execution.ParametersListUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings | Tools | Tazel. */
class TazelConfigurable(private val project: Project) :
    BoundSearchableConfigurable(TazelBundle.message("settings.title"), "tazelbrains.settings", ID) {

    internal val status = JBLabel()
    private var detection: Job? = null

    override fun createPanel(): DialogPanel {
        val application = TazelApplicationSettings.getInstance().state
        val settings = TazelProjectSettings.getInstance(project).state
        return panel {
            row(TazelBundle.message("settings.path")) {
                textFieldWithBrowseButton(FileChooserDescriptorFactory.singleFile(), project)
                    .align(AlignX.FILL)
                    .bindText({ application.tazelPath.orEmpty() }, { application.tazelPath = it.trim() })
                    .comment(TazelBundle.message("settings.path.comment"))
            }
            row("") { cell(status) }
            row(TazelBundle.message("settings.module")) {
                textField()
                    .align(AlignX.FILL)
                    .bindText({ settings.moduleDirectory.orEmpty() }, { settings.moduleDirectory = it.trim() })
                    .comment(TazelBundle.message("settings.module.comment"))
            }
            row {
                checkBox(TazelBundle.message("settings.sync.on.open"))
                    .bindSelected(settings::syncOnOpen)
            }
            row(TazelBundle.message("settings.on.change")) {
                comboBox(
                    ProjectFileChangeAction.entries,
                    textListCellRenderer { it?.let { action -> TazelBundle.message("settings.on.change.$action") } },
                ).bindItem({ settings.onProjectFileChange }, {
                    settings.onProjectFileChange = it ?: ProjectFileChangeAction.OFFER_SYNC
                })
            }
            row(TazelBundle.message("settings.extra")) {
                textField()
                    .align(AlignX.FILL)
                    .bindText({ settings.extraArguments.orEmpty() }, { settings.extraArguments = it.trim() })
                    .comment(TazelBundle.message("settings.extra.comment"))
                    .validationOnInput { field -> argumentsProblem(field.text)?.let { error(it) } }
                    .validationOnApply { field -> argumentsProblem(field.text)?.let { error(it) } }
            }
            row(TazelBundle.message("settings.compdb")) {
                comboBox(
                    CompilationDatabaseLocation.entries,
                    textListCellRenderer { it?.let { location -> TazelBundle.message("settings.compdb.$location") } },
                ).bindItem({ settings.compilationDatabaseLocation }, {
                    settings.compilationDatabaseLocation = it ?: CompilationDatabaseLocation.TAZEL_DIRECTORY
                })
            }
        }.also { detect() }
    }

    override fun apply() {
        val changed = isModified
        super.apply()
        if (!changed) return
        detect()
        TazelSyncService.getInstance(project).requestSync(TazelBundle.message("sync.reason.settings"))
    }

    override fun disposeUIResources() {
        detection?.cancel()
        super.disposeUIResources()
    }

    /** Says below the path which Tazel it means. Asking a program for its version waits for a trusted project. */
    private fun detect() {
        detection?.cancel()
        status.text = TazelBundle.message("settings.detecting")
        val trusted = TrustedProjects.isProjectTrusted(project)
        detection = TazelProjectScope.getInstance(project).scope.launch(Dispatchers.IO) {
            val text = describe(trusted)
            withContext(Dispatchers.EDT + ModalityState.any().asContextElement()) { status.text = text }
        }
    }

    /** What the settings page says about the Tazel it found. */
    internal suspend fun describe(trusted: Boolean): String = try {
        val cli = TazelCli.getInstance()
        val path = cli.locate()
        if (trusted) {
            TazelBundle.message("settings.found", path, cli.version(cli.executable()))
        } else {
            TazelBundle.message("settings.found.untrusted", path)
        }
    } catch (error: TazelUnavailableException) {
        error.message.orEmpty()
    }

    private fun argumentsProblem(text: String): String? = ParametersListUtil.parse(text)
        .firstOrNull(TazelInvocation::isForbiddenExtraArgument)
        ?.let { TazelBundle.message("run.error.argument", it) }

    companion object {
        const val ID = "co.canonique.tazelbrains.settings"
    }
}
