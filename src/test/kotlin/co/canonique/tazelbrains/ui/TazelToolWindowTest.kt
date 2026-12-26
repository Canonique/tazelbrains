// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.ui

import co.canonique.tazelbrains.TazelPlatformTestCase
import co.canonique.tazelbrains.model.SyncState
import co.canonique.tazelbrains.model.TazelSyncService
import co.canonique.tazelbrains.model.TazelWorkspace
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionUiKind
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.util.Disposer
import com.intellij.toolWindow.ToolWindowHeadlessManagerImpl
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.ui.tree.TreeUtil
import java.time.Instant
import javax.swing.tree.DefaultMutableTreeNode

class TazelToolWindowTest : TazelPlatformTestCase() {
    private val sync get() = TazelSyncService.getInstance(project)

    private fun synced(): TazelWorkspace {
        writeModule()
        val job = sync.requestSync("test")
        waitFor("sync did not finish") { job.isCompleted }
        return sync.workspace!!
    }

    private fun panel() = TazelToolWindowPanel(project, testRootDisposable)

    private fun nodes(tree: Tree) = TreeUtil.treeNodeTraverser(tree.model.root as DefaultMutableTreeNode)
        .filter(DefaultMutableTreeNode::class.java)
        .toList()

    private fun select(tree: Tree, name: String) {
        TreeUtil.selectNode(tree, nodes(tree).single { (it.userObject as? TargetEntry)?.target?.label?.name == name })
    }

    private fun rows(tree: Tree) = (0 until tree.rowCount).map { row ->
        val path = tree.getPathForRow(row)
        val node = path.lastPathComponent as DefaultMutableTreeNode
        val component = tree.cellRenderer
            .getTreeCellRendererComponent(tree, node, false, true, node.isLeaf, row, false)
        component.toString()
    }

    fun testShowsPackagesAndTargetsOnceSynced() {
        synced()
        val panel = panel()

        waitFor("the tree stayed empty") { panel.tree.rowCount > 0 }

        assertEquals(5, panel.tree.rowCount)
        assertTrue(rows(panel.tree).joinToString(), rows(panel.tree).any { "CC.Executable" in it })
        assertNull(panel.selectedTarget)
        assertFalse(panel.openSelected())
    }

    fun testKeepsTheSelectionAcrossStates() {
        val workspace = synced()
        val panel = panel()
        waitFor("the tree stayed empty") { panel.tree.rowCount > 0 }
        select(panel.tree, "util")

        panel.show(SyncState.Synced(workspace))

        assertEquals("//lib:util", panel.selectedTarget?.label.toString())
    }

    fun testSaysWhyItIsEmpty() {
        val panel = panel()
        val empty = TazelWorkspace(moduleRoot, emptyList(), emptyList(), null, Instant.EPOCH)
        val texts = listOf(
            SyncState.NotAModule,
            SyncState.Untrusted,
            SyncState.NotSynced,
            SyncState.Syncing(null),
            SyncState.Synced(empty),
            SyncState.Failed("m", null),
        ).map {
            panel.show(it)
            panel.tree.emptyText.text
        }
        assertEquals(texts.size, texts.toSet().size)
        assertTrue(texts.all(String::isNotBlank))
    }

    fun testOpensTheDeclarationOfTheSelectedTarget() {
        synced()
        val panel = panel()
        waitFor("the tree stayed empty") { panel.tree.rowCount > 0 }
        select(panel.tree, "hello_test")

        assertTrue(panel.openSelected())

        val editors = FileEditorManager.getInstance(project)
        waitFor("nothing was opened") { editors.selectedFiles.isNotEmpty() }
        assertEquals("BUILD.csx", editors.selectedFiles.single().name)
        waitFor("the caret is elsewhere") {
            val editor = editors.selectedTextEditor
            editor != null && editor.document.charsSequence.substring(editor.caretModel.offset).startsWith("\"hello_t")
        }
    }

    private fun event(action: AnAction, data: DataContext): AnActionEvent {
        val event = AnActionEvent.createEvent(action, data, null, "test", ActionUiKind.NONE, null)
        action.update(event)
        return event
    }

    private fun action(id: String) = ActionManager.getInstance().getAction("Tazel.$id")

    private fun context(target: String?, workspace: TazelWorkspace): DataContext = SimpleDataContext.builder()
        .add(CommonDataKeys.PROJECT, project)
        .add(TazelDataKeys.MODULE_ROOT, workspace.moduleRoot)
        .add(TazelDataKeys.TARGET, target?.let(workspace::target))
        .build()

    fun testEnablesActionsForTheTargetsTheyMeanSomethingFor() {
        val workspace = synced()
        fun enabled(id: String, target: String?) = event(action(id), context(target, workspace)).presentation.isEnabled

        val ids = listOf("BuildTarget", "RunTarget", "TestTarget", "OpenDeclaration")
        assertEquals(listOf(false, false, false, false), ids.map { enabled(it, null) })
        assertEquals(listOf(true, true, false, true), ids.map { enabled(it, "//:hello") })
        assertEquals(listOf(true, true, true, true), ids.map { enabled(it, "//:hello_test") })
        assertEquals(listOf(true, false, false, true), ids.map { enabled(it, "//lib:util") })
        assertTrue(enabled("Sync", null))
    }

    fun testActionsSyncBuildRunTestAndOpen() {
        val workspace = synced()
        fun perform(id: String, target: String?) {
            val action = action(id)
            action.actionPerformed(event(action, context(target, workspace)))
        }

        perform("BuildTarget", "//lib:util")
        waitFor("no build") { fake.calls().any { " build //lib:util" in it } }
        perform("RunTarget", "//:hello")
        waitFor("no run") { fake.calls().any { " run //:hello" in it } }
        perform("TestTarget", "//:hello_test")
        waitFor("no test") { fake.calls().any { " test //:hello_test" in it } }
        perform("OpenDeclaration", "//:hello")
        waitFor("nothing was opened") { FileEditorManager.getInstance(project).selectedFiles.isNotEmpty() }
        val queries = fake.calls().count { " query " in it }
        perform("Sync", null)
        waitFor("no sync") { fake.calls().count { " query " in it } > queries }
        waitFor("sync did not end") { sync.state.value is SyncState.Synced }
    }

    fun testTheFactoryBuildsThePanelInProjectsWithAModule() {
        val factory = TazelToolWindowFactory()
        assertFalse(factory.shouldBeAvailable(project))
        synced()
        assertTrue(factory.shouldBeAvailable(project))

        val window = ToolWindowHeadlessManagerImpl.MockToolWindow(project)
        factory.createToolWindowContent(project, window)

        val content = window.contentManager.contents.single()
        assertTrue(content.component is TazelToolWindowPanel)
        Disposer.register(testRootDisposable, window.disposable)
    }
}
