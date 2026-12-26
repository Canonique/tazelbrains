// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.ui

import co.canonique.tazelbrains.TazelBundle
import co.canonique.tazelbrains.TazelProjectScope
import co.canonique.tazelbrains.editor.TazelDeclarations
import co.canonique.tazelbrains.model.SyncState
import co.canonique.tazelbrains.model.TazelSyncService
import co.canonique.tazelbrains.protocol.TazelTarget
import com.intellij.icons.AllIcons
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionGroup
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.DataKey
import com.intellij.openapi.actionSystem.DataSink
import com.intellij.openapi.application.EDT
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.asContextElement
import com.intellij.openapi.application.readAction
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.SimpleToolWindowPanel
import com.intellij.ui.ColoredTreeCellRenderer
import com.intellij.ui.DoubleClickListener
import com.intellij.ui.PopupHandler
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.TreeUIHelper
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.ui.tree.TreeUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.nio.file.Path
import javax.swing.JTree
import javax.swing.KeyStroke
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel

/** What the tool window's actions read about its selection. */
object TazelDataKeys {
    @JvmField
    val TARGET: DataKey<TazelTarget> = DataKey.create("tazel.target")

    @JvmField
    val MODULE_ROOT: DataKey<Path> = DataKey.create("tazel.moduleRoot")
}

/** The content of the "Tazel" tool window: a toolbar and the tree of the packages and targets of the module. */
class TazelToolWindowPanel(private val project: Project, parent: Disposable) : SimpleToolWindowPanel(true, true) {
    private val treeModel = DefaultTreeModel(DefaultMutableTreeNode())
    internal val tree = Tree(treeModel)

    init {
        tree.isRootVisible = false
        tree.showsRootHandles = true
        tree.cellRenderer = Renderer()
        TreeUIHelper.getInstance().installTreeSpeedSearch(tree)

        object : DoubleClickListener() {
            override fun onDoubleClick(event: MouseEvent): Boolean = openSelected()
        }.installOn(tree)
        tree.registerKeyboardAction(
            { openSelected() },
            KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0),
            WHEN_FOCUSED,
        )

        val actions = ActionManager.getInstance()
        val toolbarGroup = actions.getAction("Tazel.ToolWindow.Toolbar") as ActionGroup
        val bar = actions.createActionToolbar("TazelToolWindow", toolbarGroup, true)
        bar.targetComponent = tree
        toolbar = bar.component
        PopupHandler.installPopupMenu(tree, "Tazel.ToolWindow.Popup", "TazelToolWindowPopup")
        setContent(ScrollPaneFactory.createScrollPane(tree, true))

        TazelSyncService.getInstance(project).observe(parent, ::show)
    }

    /** The selected target, or null when the selection is a package or nothing. */
    val selectedTarget: TazelTarget?
        get() {
            val node = tree.selectionPath?.lastPathComponent as? DefaultMutableTreeNode
            return (node?.userObject as? TargetEntry)?.target
        }

    override fun uiDataSnapshot(sink: DataSink) {
        super.uiDataSnapshot(sink)
        sink[TazelDataKeys.TARGET] = selectedTarget
        sink[TazelDataKeys.MODULE_ROOT] = TazelSyncService.getInstance(project).workspace?.moduleRoot
    }

    internal fun show(state: SyncState) {
        val selected = selectedTarget?.label
        val root = TazelTreeModel.build(state.current)
        treeModel.setRoot(root)
        TreeUtil.expandAll(tree)
        if (selected != null) {
            TreeUtil.treeNodeTraverser(root)
                .filter(DefaultMutableTreeNode::class.java)
                .find { (it.userObject as? TargetEntry)?.target?.label == selected }
                ?.let { TreeUtil.selectNode(tree, it) }
        }
        tree.emptyText.text = emptyText(state)
        tree.setPaintBusy(state is SyncState.Syncing)
    }

    private fun emptyText(state: SyncState): String = when (state) {
        SyncState.NotAModule -> TazelBundle.message("toolwindow.no.module")
        SyncState.Untrusted -> TazelBundle.message("toolwindow.untrusted")
        SyncState.NotSynced -> TazelBundle.message("toolwindow.not.synced")
        is SyncState.Syncing -> TazelBundle.message("toolwindow.syncing")
        is SyncState.Synced -> TazelBundle.message("toolwindow.no.targets")
        is SyncState.Failed -> TazelBundle.message("toolwindow.failed")
    }

    /** Opens the declaration of the selected target; false when there is no target selected. */
    fun openSelected(): Boolean {
        val target = selectedTarget ?: return false
        openDeclaration(project, target)
        return true
    }

    private class Renderer : ColoredTreeCellRenderer() {
        override fun customizeCellRenderer(
            tree: JTree,
            value: Any?,
            selected: Boolean,
            expanded: Boolean,
            leaf: Boolean,
            row: Int,
            hasFocus: Boolean,
        ) {
            when (val entry = (value as? DefaultMutableTreeNode)?.userObject) {
                is PackageEntry -> {
                    icon = AllIcons.Nodes.Package
                    append(entry.packageLabel)
                }

                is TargetEntry -> {
                    icon = when {
                        entry.target.isTest -> AllIcons.RunConfigurations.Junit
                        entry.target.isExecutable -> AllIcons.RunConfigurations.Application
                        else -> AllIcons.Nodes.PpLib
                    }
                    append(entry.target.label.name)
                    append("  " + entry.target.kind, SimpleTextAttributes.GRAYED_ATTRIBUTES)
                }
            }
        }
    }

    companion object {
        /** Opens the editor at the declaration of [target], of the synced module. */
        fun openDeclaration(project: Project, target: TazelTarget) {
            val root = TazelSyncService.getInstance(project).workspace?.moduleRoot ?: return
            TazelProjectScope.getInstance(project).scope.launch {
                val descriptor = readAction {
                    val element = TazelDeclarations.find(project, root, target) ?: return@readAction null
                    val file = element.containingFile.virtualFile ?: return@readAction null
                    OpenFileDescriptor(project, file, element.textOffset)
                } ?: return@launch
                withContext(Dispatchers.EDT + ModalityState.nonModal().asContextElement()) {
                    descriptor.navigate(true)
                }
            }
        }
    }
}
