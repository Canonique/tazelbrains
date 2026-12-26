// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.ui

import co.canonique.tazelbrains.TazelBundle
import co.canonique.tazelbrains.cli.TazelCommand
import co.canonique.tazelbrains.model.SyncState
import co.canonique.tazelbrains.model.TazelSyncService
import co.canonique.tazelbrains.protocol.TazelTarget
import co.canonique.tazelbrains.run.TazelLauncher
import co.canonique.tazelbrains.settings.TazelConfigurable
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.DumbAwareAction

/** "Sync Tazel Module": reads the targets again. */
class TazelSyncAction : DumbAwareAction() {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(event: AnActionEvent) {
        val project = event.project
        event.presentation.isEnabledAndVisible = project != null
        if (project != null) {
            event.presentation.isEnabled = TazelSyncService.getInstance(project).state.value !is SyncState.Syncing
        }
    }

    override fun actionPerformed(event: AnActionEvent) {
        val project = event.project ?: return
        TazelSyncService.getInstance(project).requestSync(TazelBundle.message("sync.reason.requested"))
    }
}

/** An action on the target selected in the tool window. */
abstract class TazelTargetAction : DumbAwareAction() {
    /** Whether the action means something for [target]. */
    protected open fun accepts(target: TazelTarget): Boolean = true

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(event: AnActionEvent) {
        val target = event.getData(TazelDataKeys.TARGET)
        event.presentation.isEnabled = event.project != null && target != null && accepts(target)
    }
}

/** Runs one command of Tazel on the selected target. */
abstract class TazelCommandAction(private val command: TazelCommand) : TazelTargetAction() {
    override fun actionPerformed(event: AnActionEvent) {
        val project = event.project ?: return
        val target = event.getData(TazelDataKeys.TARGET) ?: return
        val root = event.getData(TazelDataKeys.MODULE_ROOT) ?: return
        TazelLauncher.launch(project, command, target.label.toString(), root)
    }
}

class TazelBuildTargetAction : TazelCommandAction(TazelCommand.BUILD)

class TazelRunTargetAction : TazelCommandAction(TazelCommand.RUN) {
    // `tazel run` takes an executable or a test.
    override fun accepts(target: TazelTarget): Boolean = target.isExecutable || target.isTest
}

class TazelTestTargetAction : TazelCommandAction(TazelCommand.TEST) {
    override fun accepts(target: TazelTarget): Boolean = target.isTest
}

class TazelOpenDeclarationAction : TazelTargetAction() {
    override fun accepts(target: TazelTarget): Boolean = target.location != null

    override fun actionPerformed(event: AnActionEvent) {
        val project = event.project ?: return
        val target = event.getData(TazelDataKeys.TARGET) ?: return
        TazelToolWindowPanel.openDeclaration(project, target)
    }
}

class TazelSettingsAction : DumbAwareAction() {
    override fun actionPerformed(event: AnActionEvent) {
        ShowSettingsUtil.getInstance().showSettingsDialog(event.project, TazelConfigurable::class.java)
    }
}
