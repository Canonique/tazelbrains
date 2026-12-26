// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.model

import co.canonique.tazelbrains.protocol.CompileCommand
import co.canonique.tazelbrains.protocol.Label
import co.canonique.tazelbrains.protocol.Problem
import co.canonique.tazelbrains.protocol.TazelTarget
import java.nio.file.Path
import java.time.Instant

/** Where the model came from: the proposed one-shot description, or the 0.6.0 commands. */
enum class WorkspaceSource { IDE_WORKSPACE, QUERY_AND_COMPDB }

/**
 * The plugin's model of one Tazel module after a sync: its targets and the compile command of every C-family source.
 * Immutable; a sync replaces it whole.
 */
data class TazelWorkspace(
    val moduleRoot: Path,
    val targets: List<TazelTarget>,
    val compileCommands: List<CompileCommand>,
    /** The target of a compile command, by its source path, when Tazel said (only `tazel ide workspace` does). */
    val targetOfSource: Map<Path, Label>,
    val compilationDatabase: Path?,
    val source: WorkspaceSource,
    val syncedAt: Instant,
) {
    private val byLabel: Map<String, TazelTarget> = targets.associateBy { it.label.toString() }

    /** The target with [label], or null. */
    fun target(label: String): TazelTarget? = byLabel[label]

    /** The targets declared in the `BUILD.csx` at [relativeBuildFile] (module-relative, `/` separators). */
    fun targetsDeclaredIn(relativeBuildFile: String): List<TazelTarget> =
        targets.filter { it.location?.file == relativeBuildFile }

    /** The packages, sorted, each with its targets. */
    fun packages(): Map<String, List<TazelTarget>> =
        targets.groupBy { it.label.packageLabel }.toSortedMap()

    /** The compile command of [file], or null when no planned action compiles it. */
    fun compileCommandOf(file: Path): CompileCommand? {
        val normalized = file.toAbsolutePath().normalize()
        return compileCommands.firstOrNull { it.resolvedFile() == normalized }
    }
}

/** The state the tool window and the actions show. */
sealed interface SyncState {
    /** The project has no MODULE.csx at the module root. */
    data object NotAModule : SyncState

    /** The project is not trusted: Tazel would run its project files (C# scripts), so nothing runs. */
    data object Untrusted : SyncState

    /** No sync has run yet. */
    data object NotSynced : SyncState

    /** A sync is running; [previous] is the model before it, if any. */
    data class Syncing(val previous: TazelWorkspace?) : SyncState

    /** The last sync succeeded. */
    data class Synced(val workspace: TazelWorkspace) : SyncState

    /** The last sync failed; [previous] is the last good model, if any. */
    data class Failed(val message: String, val problems: List<Problem>, val previous: TazelWorkspace?) : SyncState

    /** The model to show, whatever the state. */
    val current: TazelWorkspace?
        get() = when (this) {
            is Synced -> workspace
            is Syncing -> previous
            is Failed -> previous
            else -> null
        }
}
