// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.ui

import co.canonique.tazelbrains.model.TazelWorkspace
import co.canonique.tazelbrains.protocol.TazelTarget
import javax.swing.tree.DefaultMutableTreeNode

/** A package in the tool window's tree. */
data class PackageEntry(val packageLabel: String)

/** A target in the tool window's tree. */
data class TargetEntry(val target: TazelTarget)

/** The tree of the tool window: packages and their targets, both sorted. */
object TazelTreeModel {
    fun build(workspace: TazelWorkspace?): DefaultMutableTreeNode {
        val root = DefaultMutableTreeNode()
        for ((packageLabel, targets) in workspace?.packages().orEmpty()) {
            val packageNode = DefaultMutableTreeNode(PackageEntry(packageLabel))
            targets.sortedBy { it.label.name }.forEach { packageNode.add(DefaultMutableTreeNode(TargetEntry(it))) }
            root.add(packageNode)
        }
        return root
    }
}
