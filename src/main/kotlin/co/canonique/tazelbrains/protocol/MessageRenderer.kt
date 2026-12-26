// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.protocol

import java.util.Locale

/**
 * Turns Tazel's JSONL messages back into plain console text, close to what `--message-format=script-friendly-stdio`
 * prints, so a console shows readable lines while the plugin keeps the structure.
 * Every rendered message ends with a line feed.
 */
object MessageRenderer {
    /** What the console shows for [message]. */
    fun render(message: TazelMessage): String = when (message) {
        is TazelMessage.Status -> "INFO ${message.text}\n"

        is TazelMessage.Action -> buildString {
            append(
                '[',
            ).append(
                message.done,
            ).append('/').append(message.total).append("] ").append(message.description).append('\n')
            appendBlock(message.output)
        }

        is TazelMessage.ActionFailed -> buildString {
            append("FAILED ").append(message.description).append('\n')
            if (message.command.isNotEmpty()) {
                append(
                    "  ",
                ).append(message.command.joinToString(" ", transform = ::quote)).append('\n')
            }
            appendBlock(message.output)
        }

        is TazelMessage.Error -> buildString {
            append(
                if (message.code !=
                    null
                ) {
                    "error[${message.code}]: "
                } else {
                    "error: "
                },
            ).append(message.message).append('\n')
            message.help?.let { append("  help: ").append(it).append('\n') }
            message.code?.let { append("  more: tazel explain ").append(it).append('\n') }
        }

        is TazelMessage.Diagnostic -> buildString {
            if (message.file != null) {
                append(message.file)
                message.line?.let { append(':').append(it) }
                message.column?.let { append(':').append(it) }
                append(": ")
            }
            append(
                if (message.code !=
                    null
                ) {
                    "error[${message.code}]: "
                } else {
                    "error: "
                },
            ).append(message.message).append('\n')
            message.help?.let { append("  help: ").append(it).append('\n') }
        }

        is TazelMessage.Warning -> "warning: ${message.message}\n"

        is TazelMessage.Success -> "SUCCESS ${message.message}\n"

        is TazelMessage.Test -> buildString {
            append(message.status.wireName.uppercase(Locale.ROOT)).append(' ').append(message.label)
            message.seconds?.let { append(String.format(Locale.ROOT, " (%.3f s)", it)) }
            append('\n')
        }

        is TazelMessage.TestSummary ->
            "TESTS ${message.passed} passed, ${message.failed} failed, ${message.total} total\n"

        is TazelMessage.TestLog -> buildString {
            append("LOG ").append(message.label).append('\n')
            appendBlock(message.log)
        }

        is TazelMessage.Output -> message.text.trimEnd('\n') + "\n"

        is TazelMessage.Table -> buildString {
            append(message.columns.joinToString("\t")).append('\n')
            message.rows.forEach { append(it.joinToString("\t")).append('\n') }
        }

        is TazelMessage.Unknown -> message.json + "\n"

        is TazelMessage.Text -> message.text.trimEnd('\n') + "\n"
    }

    private fun StringBuilder.appendBlock(text: String?) {
        if (!text.isNullOrEmpty()) append(text.trimEnd('\n')).append('\n')
    }

    private fun quote(argument: String): String =
        if (argument.isNotEmpty() && argument.none { it.isWhitespace() || it in "'\"\\$`" }) {
            argument
        } else {
            "'" + argument.replace("'", "'\\''") + "'"
        }
}
