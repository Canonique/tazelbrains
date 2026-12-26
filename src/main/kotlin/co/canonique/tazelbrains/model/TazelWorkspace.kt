// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.model

import co.canonique.tazelbrains.protocol.CompileCommand
import co.canonique.tazelbrains.protocol.Label
import co.canonique.tazelbrains.protocol.TazelTarget
import java.nio.file.Path
import java.time.Instant

/**
 * The plugin's model of one Tazel module after a sync: its targets and, when a compilation database was written, the
 * compile command of every C-family source. Immutable; a sync replaces it whole.
 */
data class TazelWorkspace(
    val moduleRoot: Path,
    val targets: List<TazelTarget>,
    val compileCommands: List<CompileCommand>,
    val compilationDatabase: Path?,
    val syncedAt: Instant,
) {
    private val byLabel: Map<String, TazelTarget> = targets.associateBy { it.label.toString() }

    /** The target with [label], in any way it may be written (`//pkg`, `:name` of the root package), or null. */
    fun target(label: String): TazelTarget? {
        val text = if (label.startsWith(":")) "//$label" else label
        return byLabel[text] ?: Label.parse(text)?.let { byLabel[it.toString()] }
    }

    /** The targets declared in the `BUILD.csx` at [relativeBuildFile] (module-relative, `/` separators). */
    fun targetsDeclaredIn(relativeBuildFile: String): List<TazelTarget> =
        targets.filter { it.location?.file == relativeBuildFile }

    /** The packages, sorted, each with its targets. */
    fun packages(): Map<String, List<TazelTarget>> = targets.groupBy { it.label.packageLabel }.toSortedMap()

    /** The compile command of [file], or null when no planned action compiles it. */
    fun compileCommandOf(file: Path): CompileCommand? {
        val normalized = file.toAbsolutePath().normalize()
        return compileCommands.firstOrNull { it.resolvedFile() == normalized }
    }
}

/** The state the tool window and the actions show. */
sealed interface SyncState {
    /** The project has no MODULE.csx at or above its directory. */
    data object NotAModule : SyncState

    /** The project is not trusted: Tazel would run its project files (C# scripts), so nothing runs. */
    data object Untrusted : SyncState

    /** No sync has run yet. */
    data object NotSynced : SyncState

    /** A sync is running; [previous] is the model before it, if any. */
    data class Syncing(val previous: TazelWorkspace?) : SyncState

    /** The last sync succeeded; [warning] says what did not work beside the targets. */
    data class Synced(val workspace: TazelWorkspace, val warning: String? = null) : SyncState

    /** The last sync failed; [previous] is the last good model, if any. */
    data class Failed(val message: String, val previous: TazelWorkspace?) : SyncState

    /** The model to show, whatever the state. */
    val current: TazelWorkspace?
        get() = when (this) {
            is Synced -> workspace
            is Syncing -> previous
            is Failed -> previous
            else -> null
        }
}
