// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.ui

import co.canonique.tazelbrains.model.TazelSyncService
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.content.ContentFactory

/** The "Tazel" tool window, shown in projects that have a module. */
class TazelToolWindowFactory :
    ToolWindowFactory,
    DumbAware {
    override fun shouldBeAvailable(project: Project): Boolean = TazelSyncService.getInstance(project).moduleFound

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = TazelToolWindowPanel(project, toolWindow.disposable)
        val content = ContentFactory.getInstance().createContent(panel, null, false)
        content.preferredFocusableComponent = panel.tree
        toolWindow.contentManager.addContent(content)
    }
}
