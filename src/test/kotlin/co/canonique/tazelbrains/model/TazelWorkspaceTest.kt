// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.model

import co.canonique.tazelbrains.protocol.CompileCommand
import co.canonique.tazelbrains.protocol.Label
import co.canonique.tazelbrains.protocol.SourceLocation
import co.canonique.tazelbrains.protocol.TazelTarget
import co.canonique.tazelbrains.ui.PackageEntry
import co.canonique.tazelbrains.ui.TargetEntry
import co.canonique.tazelbrains.ui.TazelTreeModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Path
import java.time.Instant
import javax.swing.tree.DefaultMutableTreeNode

class TazelWorkspaceTest {
    private fun target(label: String, kind: String, file: String) =
        TazelTarget(Label.parse(label)!!, kind, SourceLocation(file, 1), emptyList())

    private val workspace = TazelWorkspace(
        Path.of("/m"),
        listOf(
            target("//lib:z", "CC.StaticLibrary", "lib/BUILD.csx"),
            target("//:app", "CC.Executable", "BUILD.csx"),
            target("//lib:a", "CC.Test", "lib/BUILD.csx"),
        ),
        listOf(CompileCommand("/m", "app.c", listOf("cc"), null)),
        null,
        Instant.EPOCH,
    )

    @Test
    fun findsTargetsAndCommands() {
        assertNotNull(workspace.target("//:app"))
        assertNotNull(workspace.target(":app"))
        assertNotNull(workspace.target("//lib:a"))
        assertNull(workspace.target("//:none"))
        assertNull(workspace.target("..."))
        assertEquals(2, workspace.targetsDeclaredIn("lib/BUILD.csx").size)
        assertEquals("app.c", workspace.compileCommandOf(Path.of("/m/app.c"))?.file)
        assertNull(workspace.compileCommandOf(Path.of("/m/other.c")))
    }

    @Test
    fun theTreeHoldsPackagesAndTargetsSorted() {
        val tree = TazelTreeModel.build(workspace)
        val rows = tree.depthFirstEnumeration().toList().filterIsInstance<DefaultMutableTreeNode>()
            .mapNotNull {
                when (val entry = it.userObject) {
                    is PackageEntry -> entry.packageLabel
                    is TargetEntry -> entry.target.label.name
                    else -> null
                }
            }
        assertEquals(listOf("app", "//", "a", "z", "//lib"), rows)
        assertEquals(0, TazelTreeModel.build(null).childCount)
    }

    @Test
    fun everyStateSaysWhichModelToShow() {
        assertEquals(workspace, SyncState.Synced(workspace).current)
        assertEquals(workspace, SyncState.Syncing(workspace).current)
        assertEquals(workspace, SyncState.Failed("m", workspace).current)
        listOf(SyncState.NotAModule, SyncState.Untrusted, SyncState.NotSynced).forEach { assertNull(it.current) }
    }
}
