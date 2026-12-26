// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.run

import co.canonique.tazelbrains.cli.TazelCommand
import co.canonique.tazelbrains.cli.TazelInvocation

/**
 * The commands of one execution. `run` is two: `tazel build` with structured messages, so that errors lead to their
 * line, and then `tazel run` in plain text, so that the program's output comes through as it is.
 */
data class TazelRunPlan(
    val command: TazelCommand,
    /** The command whose messages are read. */
    val structured: TazelInvocation,
    /** The command that runs the program after [structured] succeeded, for `run`. */
    val program: TazelInvocation?,
    /** The module root the configuration names; empty for the project's. */
    val moduleDirectory: String,
    val title: String,
) {
    companion object {
        /** The plan of [configuration], which [TazelRunConfiguration.problem] found nothing wrong with. */
        fun of(configuration: TazelRunConfiguration): TazelRunPlan {
            val command = configuration.command
            val structured = TazelInvocation.forCommand(
                if (command == TazelCommand.RUN) TazelCommand.BUILD else command,
                configuration.targets,
                configuration.mode,
                configuration.platform,
                configuration.extraArguments,
            )
            val program = if (command == TazelCommand.RUN) {
                TazelInvocation.runProgram(
                    configuration.targets.single(),
                    configuration.mode,
                    configuration.platform,
                    configuration.extraArguments,
                    configuration.programArguments,
                )
            } else {
                null
            }
            return TazelRunPlan(
                command,
                structured,
                program,
                configuration.options.moduleDirectory.orEmpty(),
                "tazel ${command.word} ${configuration.targets.joinToString(" ")}",
            )
        }
    }
}
