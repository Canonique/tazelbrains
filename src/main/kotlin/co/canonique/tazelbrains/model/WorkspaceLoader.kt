// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.model

import co.canonique.tazelbrains.cli.TazelInvocation
import co.canonique.tazelbrains.cli.TazelResult
import co.canonique.tazelbrains.protocol.CompileCommands
import co.canonique.tazelbrains.protocol.Problem
import co.canonique.tazelbrains.protocol.ProblemParser
import co.canonique.tazelbrains.protocol.QueryTargets
import co.canonique.tazelbrains.protocol.TazelMessage
import co.canonique.tazelbrains.protocol.WorkspaceDescription
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock

/** The outcome of loading a workspace model. */
sealed interface LoadResult {
    data class Loaded(val workspace: TazelWorkspace, val ideWorkspaceSupported: Boolean) : LoadResult
    data class Failed(val message: String, val problems: List<Problem>, val ideWorkspaceSupported: Boolean?) : LoadResult
}

/**
 * Builds the [TazelWorkspace] of a module from Tazel's machine-readable outputs; free of the IDE so it is tested on
 * its own.
 *
 * It first asks for `tazel ide workspace` (docs/tazel-contract.md §2) unless an earlier sync learned that this Tazel
 * does not have it; then, as with Tazel 0.6.0, it reads the targets from `tazel query --output streamed-jsonproto
 * //...` and the compile commands from `tazel ide compdb`. Each command runs in the module root.
 */
class WorkspaceLoader(
    private val run: suspend (TazelInvocation) -> TazelResult,
    private val readText: (Path) -> String = { Files.readString(it) },
    private val clock: Clock = Clock.systemUTC(),
) {
    /**
     * Loads the model of [moduleRoot]. [compilationDatabase] is where `ide compdb` writes; [ideWorkspaceSupported]
     * is what the last sync learned (null: not known yet).
     */
    suspend fun load(
        moduleRoot: Path,
        compilationDatabase: Path,
        mode: String?,
        platform: String?,
        ideWorkspaceSupported: Boolean?,
    ): LoadResult {
        var supported = ideWorkspaceSupported
        if (supported != false) {
            val result = run(TazelInvocation.workspace(mode, platform))
            if (result.succeeded) {
                val description = try {
                    WorkspaceDescription.parse(result.outputLines.joinToString("\n"))
                } catch (error: IllegalArgumentException) {
                    return LoadResult.Failed("tazel ide workspace: ${error.message}", emptyList(), true)
                }
                return writeDatabaseAndFinish(moduleRoot, compilationDatabase, mode, platform, description)
            }
            if (isUnknownCommand(result)) {
                supported = false
            } else {
                return failure("tazel ide workspace", result, true)
            }
        }

        val query = run(TazelInvocation.query())
        if (!query.succeeded) return failure("tazel query", query, supported)
        val targets = QueryTargets.parse(query.outputLines.asSequence())

        Files.createDirectories(compilationDatabase.parent)
        val compdb = run(TazelInvocation.compdb(compilationDatabase.toString(), mode, platform))
        if (!compdb.succeeded) return failure("tazel ide compdb", compdb, supported)
        val commands = try {
            CompileCommands.parse(readText(compilationDatabase))
        } catch (error: IllegalArgumentException) {
            return LoadResult.Failed("tazel ide compdb: ${error.message}", emptyList(), supported)
        }

        val workspace = TazelWorkspace(
            moduleRoot = moduleRoot,
            targets = targets,
            compileCommands = commands,
            targetOfSource = emptyMap(),
            compilationDatabase = compilationDatabase,
            source = WorkspaceSource.QUERY_AND_COMPDB,
            syncedAt = clock.instant(),
        )
        return LoadResult.Loaded(workspace, ideWorkspaceSupported = false)
    }

    private suspend fun writeDatabaseAndFinish(
        moduleRoot: Path,
        compilationDatabase: Path,
        mode: String?,
        platform: String?,
        description: WorkspaceDescription,
    ): LoadResult {
        // The description has the commands already; compdb still writes the file CLion and clangd read.
        Files.createDirectories(compilationDatabase.parent)
        val compdb = run(TazelInvocation.compdb(compilationDatabase.toString(), mode, platform))
        if (!compdb.succeeded) return failure("tazel ide compdb", compdb, true)

        val targetOfSource = description.compileCommands.mapNotNull { labelled ->
            val file = labelled.command.resolvedFile() ?: return@mapNotNull null
            labelled.label?.let { file to it }
        }.toMap()
        val workspace = TazelWorkspace(
            moduleRoot = moduleRoot,
            targets = description.targets,
            compileCommands = description.compileCommands.map { it.command },
            targetOfSource = targetOfSource,
            compilationDatabase = compilationDatabase,
            source = WorkspaceSource.IDE_WORKSPACE,
            syncedAt = clock.instant(),
        )
        return LoadResult.Loaded(workspace, ideWorkspaceSupported = true)
    }

    private fun failure(what: String, result: TazelResult, supported: Boolean?): LoadResult.Failed {
        val errors = result.errors
        val problems = result.messages.flatMap(ProblemParser::fromMessage)
        val message = when {
            errors.isNotEmpty() -> errors.joinToString("; ") { (it.code?.let { code -> "error[$code]: " } ?: "") + it.message }
            result.stderr.isNotBlank() -> result.stderr.trim().lineSequence().first()
            else -> "exited with ${result.exitCode}"
        }
        return LoadResult.Failed("$what: $message", problems, supported)
    }

    companion object {
        /**
         * Whether [result] says the command does not exist in this Tazel: exit 2 with an `E0100` (command line)
         * error about `tazel ide`, as 0.6.0 answers `tazel ide workspace` ("tazel ide takes compdb"). Another command
         * line error (a bad `--platform`) is not taken for a missing command.
         */
        fun isUnknownCommand(result: TazelResult): Boolean =
            result.exitCode == 2 && result.messages.any {
                it is TazelMessage.Error && it.code == "E0100" && it.message.startsWith("tazel ide ")
            }
    }
}
