// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.protocol

/** How serious a [Problem] is. */
enum class Severity { ERROR, WARNING, INFO }

/**
 * A problem at a place in a file, from a Tazel `diagnostic`, from the message of a Tazel `error` that names places
 * (`BUILD.csx:11:28: CS0117: ...`), or from what a compiler or linker printed.
 *
 * [file] is as it was printed: relative to the module root (Tazel runs compilers there) or absolute. [line] and
 * [column] are 1-based; [column] is null when the tool gave none.
 */
data class Problem(
    val file: String,
    val line: Int,
    val column: Int?,
    val severity: Severity,
    val message: String,
    val code: String? = null,
)

/**
 * Finds [Problem]s in Tazel's messages and in the text compilers print.
 *
 * Tazel 0.8 reports an error of a project file as an `error` whose message names the place, one line per error, and a
 * compiler error only as the `output` of an `action-failed` (warnings as the `output` of an `action`). So the text is
 * read, conservatively: a line that does not have the shape of a diagnostic is not one.
 */
object ProblemParser {
    /** The most problems one message gives; a compiler can print millions. */
    const val MAX_PROBLEMS = 500

    // A line longer than this is not a diagnostic, and the patterns below are not tried on it.
    private const val MAX_DIAGNOSTIC_CHARS = 4096

    // GCC, Clang and Zig: "file:line:col: error: message" (the column is optional for GCC).
    private val gccLike = Regex(
        """^((?:[A-Za-z]:)?[^:\r\n]+?):(\d+):(?:(\d+):)?\s*(fatal error|error|warning|note|remark):\s*(.*)$""",
    )

    // MSVC and clang-cl: "file(line,col): error C2065: message" or "file(line): warning C4996: message".
    private val msvcLike = Regex(
        """^((?:[A-Za-z]:)?[^(\r\n]+?)\((\d+)(?:,(\d+))?\)\s*:\s*(fatal error|error|warning|note)\s*([A-Z]+\d+)?\s*:\s*(.*)$""",
    )

    // GNU ld with debug information: "/dir/main.c:2:(.text+0x10): undefined reference to `x'".
    private val linkerLike = Regex(
        """^((?:[A-Za-z]:)?[^:\r\n]+?):(\d+):\(\.[^)]*\):\s*((?:undefined reference|multiple definition).*)$""",
    )

    // A Tazel error about a project file, in the three shapes Tazel 0.8.3 writes:
    // "BUILD.csx:11:28: CS0117: message", "BUILD.csx:2: message" and "lib/BUILD.csx: 2: Exception: message".
    private val scriptPlace = Regex(
        """^((?:[A-Za-z]:)?[^:\r\n]+?\.csx):\s?(\d+):(?:(\d+):)?\s*(?:([A-Z]+\d+):\s*)?(.*)$""",
    )

    /** The problems that [message] carries, possibly none. */
    fun fromMessage(message: TazelMessage): List<Problem> = when (message) {
        is TazelMessage.Diagnostic -> listOfNotNull(fromDiagnostic(message))
        is TazelMessage.Error -> fromScriptError(message)
        is TazelMessage.ActionFailed -> fromCompilerOutput(message.output.orEmpty())
        is TazelMessage.Action -> fromCompilerOutput(message.output.orEmpty())
        else -> emptyList()
    }

    private fun fromDiagnostic(message: TazelMessage.Diagnostic): Problem? {
        val file = message.file ?: return null
        val line = message.line?.takeIf { it > 0 } ?: return null
        return Problem(file, line, message.column?.takeIf { it > 0 }, Severity.ERROR, message.message, message.code)
    }

    /** The places a Tazel error names about project files, one for each line of its message that names one. */
    fun fromScriptError(error: TazelMessage.Error): List<Problem> =
        error.message.lineSequence().filter { it.length <= MAX_DIAGNOSTIC_CHARS }.mapNotNull { text ->
            val match = scriptPlace.matchEntire(text.trimEnd('\r')) ?: return@mapNotNull null
            val (file, line, column, code, rest) = match.destructured
            val lineNumber = line.toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            Problem(
                file = file,
                line = lineNumber,
                column = column.toIntOrNull()?.takeIf { it > 0 },
                severity = Severity.ERROR,
                message = rest,
                code = code.ifEmpty { error.code },
            )
        }.take(MAX_PROBLEMS).toList()

    /** The diagnostics a compiler or linker printed, in order, each once. */
    fun fromCompilerOutput(output: String): List<Problem> {
        if (output.isEmpty()) return emptyList()
        return output.lineSequence()
            .filter { it.length <= MAX_DIAGNOSTIC_CHARS }
            .mapNotNull { parseCompilerLine(it.trimEnd('\r')) }
            .distinct()
            .take(MAX_PROBLEMS)
            .toList()
    }

    private fun parseCompilerLine(line: String): Problem? {
        gccLike.matchEntire(line)?.let { match ->
            val (file, lineNo, column, severity, text) = match.destructured
            val number = lineNo.toIntOrNull()?.takeIf { it > 0 } ?: return null
            return Problem(file, number, column.toIntOrNull()?.takeIf { it > 0 }, severityOf(severity), text)
        }
        linkerLike.matchEntire(line)?.let { match ->
            val (file, lineNo, text) = match.destructured
            val number = lineNo.toIntOrNull()?.takeIf { it > 0 } ?: return null
            return Problem(file, number, null, Severity.ERROR, text)
        }
        val msvc = msvcLike.matchEntire(line) ?: return null
        val (file, lineNo, column, severity, code, text) = msvc.destructured
        val number = lineNo.toIntOrNull()?.takeIf { it > 0 } ?: return null
        val columnNumber = column.toIntOrNull()?.takeIf { it > 0 }
        return Problem(file.trim(), number, columnNumber, severityOf(severity), text, code.ifEmpty { null })
    }

    private fun severityOf(word: String): Severity = when (word) {
        "fatal error", "error" -> Severity.ERROR
        "warning" -> Severity.WARNING
        else -> Severity.INFO
    }
}
