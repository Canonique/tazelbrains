// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.protocol

/** How serious a [Problem] is. */
enum class Severity { ERROR, WARNING, INFO }

/**
 * A problem at a place in a file, from a Tazel `diagnostic`, from the message of a Tazel `error` that names a place
 * (`BUILD.csx:11:28: CS0117: ...`), or from what a compiler printed in an `action-failed`.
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
 * Tazel 0.6.0 reports a C# error of a project file as an `error` whose message starts with the place, and a compiler
 * error only as the `output` of an `action-failed`; the contract in docs/tazel-contract.md asks for `diagnostic`
 * messages for both. Until then this reads the text, conservatively: a line that does not have the shape of a
 * diagnostic is not one.
 */
object ProblemParser {
    // GCC, Clang and Zig: "file:line:col: error: message" (the column is optional for GCC).
    private val gccLike = Regex(
        """^((?:[A-Za-z]:)?[^:\r\n]+?):(\d+):(?:(\d+):)?\s*(fatal error|error|warning|note|remark):\s*(.*)$""",
    )

    // MSVC and clang-cl: "file(line,col): error C2065: message" or "file(line): warning C4996: message".
    private val msvcLike = Regex(
        """^((?:[A-Za-z]:)?[^(\r\n]+?)\((\d+)(?:,(\d+))?\)\s*:\s*(fatal error|error|warning|note)\s*([A-Z]+\d+)?\s*:\s*(.*)$""",
    )

    // A Tazel error about a project file: "BUILD.csx:11:28: CS0117: message".
    private val scriptPlace = Regex("""^((?:[A-Za-z]:)?[^:\r\n]+?\.csx):(\d+):(\d+):\s*(?:([A-Z]+\d+):\s*)?(.*)$""")

    /** The problems that [message] carries, possibly none. */
    fun fromMessage(message: TazelMessage): List<Problem> = when (message) {
        is TazelMessage.Diagnostic -> {
            val file = message.file
            val line = message.line
            if (file != null && line != null && line > 0) {
                listOf(Problem(file, line, message.column?.takeIf { it > 0 }, Severity.ERROR, message.message, message.code))
            } else {
                emptyList()
            }
        }
        is TazelMessage.Error -> listOfNotNull(fromScriptError(message))
        is TazelMessage.ActionFailed -> fromCompilerOutput(message.output.orEmpty())
        is TazelMessage.Action -> fromCompilerOutput(message.output.orEmpty())
        else -> emptyList()
    }

    /** The place of a Tazel error about a project file, or null when the message names none. */
    fun fromScriptError(error: TazelMessage.Error): Problem? {
        val match = scriptPlace.matchEntire(error.message.lineSequence().firstOrNull().orEmpty()) ?: return null
        val (file, line, column, code, text) = match.destructured
        val lineNumber = line.toIntOrNull()?.takeIf { it > 0 } ?: return null
        return Problem(
            file = file,
            line = lineNumber,
            column = column.toIntOrNull()?.takeIf { it > 0 },
            severity = Severity.ERROR,
            message = text,
            code = code.ifEmpty { error.code },
        )
    }

    /** The diagnostics a compiler printed, in order. */
    fun fromCompilerOutput(output: String): List<Problem> {
        if (output.isEmpty()) return emptyList()
        val problems = ArrayList<Problem>()
        for (raw in output.lineSequence()) {
            parseCompilerLine(raw.trimEnd('\r'))?.let(problems::add)
        }
        return problems
    }

    private fun parseCompilerLine(line: String): Problem? {
        val gcc = gccLike.matchEntire(line)
        if (gcc != null) {
            val (file, lineNo, column, severity, text) = gcc.destructured
            val number = lineNo.toIntOrNull()?.takeIf { it > 0 } ?: return null
            return Problem(file, number, column.toIntOrNull()?.takeIf { it > 0 }, severityOf(severity), text)
        }

        val msvc = msvcLike.matchEntire(line) ?: return null
        val (file, lineNo, column, severity, code, text) = msvc.destructured
        val number = lineNo.toIntOrNull()?.takeIf { it > 0 } ?: return null
        return Problem(file.trim(), number, column.toIntOrNull()?.takeIf { it > 0 }, severityOf(severity), text, code.ifEmpty { null })
    }

    private fun severityOf(word: String): Severity = when (word) {
        "fatal error", "error" -> Severity.ERROR
        "warning" -> Severity.WARNING
        else -> Severity.INFO
    }
}
