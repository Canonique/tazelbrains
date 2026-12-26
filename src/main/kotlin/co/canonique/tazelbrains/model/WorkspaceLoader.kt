// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.model

import co.canonique.tazelbrains.TazelBundle
import co.canonique.tazelbrains.cli.TazelInvocation
import co.canonique.tazelbrains.cli.TazelResult
import co.canonique.tazelbrains.protocol.CompileCommand
import co.canonique.tazelbrains.protocol.CompileCommands
import co.canonique.tazelbrains.protocol.Problem
import co.canonique.tazelbrains.protocol.ProblemParser
import co.canonique.tazelbrains.protocol.QueryTargets
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock

/** A command of a sync that did not succeed: what to say and the places it named. */
data class LoadFailure(val message: String, val problems: List<Problem>)

/** The outcome of loading a workspace model. */
sealed interface LoadResult {
    /** The targets were read; [warning] says why the compilation database was not written, if it was not. */
    data class Loaded(val workspace: TazelWorkspace, val warning: LoadFailure?) : LoadResult

    data class Failed(val failure: LoadFailure) : LoadResult
}

/**
 * Builds the [TazelWorkspace] of a module from Tazel's machine-readable outputs; free of the IDE so it is tested on
 * its own.
 *
 * The targets come from `tazel query --output streamed-jsonproto //...`. The compile commands come from
 * `tazel ide compdb`, which needs a C compiler and plans every C-family target; when it fails the targets still count.
 * Each command runs in the module root.
 */
class WorkspaceLoader(
    private val run: suspend (TazelInvocation) -> TazelResult,
    private val readText: (Path) -> String = ::readBounded,
    private val clock: Clock = Clock.systemUTC(),
) {
    /** Loads the model of [moduleRoot]; [compilationDatabase] is where `ide compdb` writes, null for nowhere. */
    suspend fun load(moduleRoot: Path, compilationDatabase: Path?): LoadResult {
        val query = run(TazelInvocation.query())
        if (!query.succeeded) return LoadResult.Failed(failure("tazel query", query))
        val targets = QueryTargets.parse(query.outputLines.asSequence())

        var commands = emptyList<CompileCommand>()
        var warning: LoadFailure? = null
        if (compilationDatabase != null) {
            try {
                Files.createDirectories(compilationDatabase.parent)
                val compdb = run(TazelInvocation.compdb(compilationDatabase.toString()))
                if (compdb.succeeded) {
                    commands = CompileCommands.parse(readText(compilationDatabase))
                } else {
                    warning = failure("tazel ide compdb", compdb)
                }
            } catch (error: IOException) {
                warning = LoadFailure("tazel ide compdb: ${error.message}", emptyList())
            } catch (error: IllegalArgumentException) {
                warning = LoadFailure("tazel ide compdb: ${error.message}", emptyList())
            }
        }

        val workspace = TazelWorkspace(
            moduleRoot = moduleRoot,
            targets = targets,
            compileCommands = commands,
            compilationDatabase = compilationDatabase.takeIf { warning == null },
            syncedAt = clock.instant(),
        )
        return LoadResult.Loaded(workspace, warning)
    }

    private fun failure(what: String, result: TazelResult): LoadFailure {
        val errors = result.errors
        val problems = result.messages.flatMap(ProblemParser::fromMessage).distinct()
        val message = when {
            errors.isNotEmpty() -> errors.joinToString("; ") {
                (it.code?.let { code -> "error[$code]: " } ?: "") +
                    it.message
            }

            result.stderr.isNotBlank() -> result.stderr.trim().lineSequence().first()

            else -> TazelBundle.message("tazel.exit.code", result.exitCode)
        }
        return LoadFailure("$what: $message", problems)
    }

    private companion object {
        fun readBounded(path: Path): String {
            val size = Files.size(path)
            if (size >
                CompileCommands.MAX_CHARS
            ) {
                throw IOException("$path is larger than ${CompileCommands.MAX_CHARS} bytes")
            }
            return Files.readString(path)
        }
    }
}
