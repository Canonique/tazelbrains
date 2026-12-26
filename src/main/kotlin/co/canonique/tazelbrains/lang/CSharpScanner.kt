// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.lang

/** The kinds of token [CSharpScanner] tells apart. */
enum class CsToken {
    WHITE_SPACE,
    LINE_COMMENT,
    BLOCK_COMMENT,
    DIRECTIVE,
    STRING,
    CHARACTER,
    NUMBER,
    IDENTIFIER,
    KEYWORD,
    LPAREN,
    RPAREN,
    LBRACE,
    RBRACE,
    LBRACKET,
    RBRACKET,
    DOT,
    COMMA,
    SEMICOLON,
    OPERATOR,
    BAD_CHARACTER,
}

/**
 * A small scanner of C# text, free of the IDE: enough for highlighting and for finding the target declarations of a
 * `BUILD.csx`. It never fails: what it cannot read is a one-character [CsToken.BAD_CHARACTER], and an unterminated
 * comment or string runs to the end of the text. Every token is read whole, so the scanner restarts anywhere a token
 * starts (state 0), which is what the IDE's incremental lexing needs.
 *
 * Strings: regular `"..."`, verbatim `@"..."`, interpolated `$"..."` and `$@"..."`/`@$"..."` (holes may hold
 * strings of their own), raw `"""..."""` with any number of quotes and `$`s, and UTF-8 literals (`"..."u8`).
 */
class CSharpScanner(private val text: CharSequence, private val end: Int = text.length) {
    private var holeDepth = 0

    /** Reads the token at [start]; returns its kind and its end offset. [start] must be below [end]. */
    fun scan(start: Int): Pair<CsToken, Int> {
        val c = text[start]
        return when {
            c.isWhitespace() -> CsToken.WHITE_SPACE to skipWhile(start) { it.isWhitespace() }

            c == '/' && peek(start + 1) == '/' -> CsToken.LINE_COMMENT to lineEnd(start)

            c == '/' && peek(start + 1) == '*' -> CsToken.BLOCK_COMMENT to blockCommentEnd(start)

            c == '#' && isLineStart(start) -> CsToken.DIRECTIVE to lineEnd(start)

            isStringStart(start) -> CsToken.STRING to stringEnd(start)

            c == '\'' -> CsToken.CHARACTER to characterEnd(start)

            c.isDigit() || (c == '.' && peek(start + 1)?.isDigit() == true) -> CsToken.NUMBER to numberEnd(start)

            c == '@' && peek(start + 1)?.let(::isIdentifierStart) == true ->
                CsToken.IDENTIFIER to
                    identifierEnd(start + 1)

            isIdentifierStart(c) -> {
                val stop = identifierEnd(start)
                val word = text.subSequence(start, stop).toString()
                (if (word in TazelTokenTypes.KEYWORDS) CsToken.KEYWORD else CsToken.IDENTIFIER) to stop
            }

            c == '(' -> CsToken.LPAREN to start + 1

            c == ')' -> CsToken.RPAREN to start + 1

            c == '{' -> CsToken.LBRACE to start + 1

            c == '}' -> CsToken.RBRACE to start + 1

            c == '[' -> CsToken.LBRACKET to start + 1

            c == ']' -> CsToken.RBRACKET to start + 1

            c == '.' -> CsToken.DOT to start + 1

            c == ',' -> CsToken.COMMA to start + 1

            c == ';' -> CsToken.SEMICOLON to start + 1

            c in OPERATOR_CHARS -> CsToken.OPERATOR to skipWhile(start) { it in OPERATOR_CHARS }

            else -> CsToken.BAD_CHARACTER to start + 1
        }
    }

    /** Every token from [start] to the end, in order, as (kind, start, end). */
    fun tokens(start: Int = 0): List<Triple<CsToken, Int, Int>> {
        val tokens = ArrayList<Triple<CsToken, Int, Int>>()
        var offset = start
        while (offset < end) {
            val (kind, stop) = scan(offset)
            check(stop > offset) { "the scanner did not advance at $offset" }
            tokens += Triple(kind, offset, stop)
            offset = stop
        }
        return tokens
    }

    private fun peek(index: Int): Char? = if (index < end) text[index] else null

    private inline fun skipWhile(start: Int, predicate: (Char) -> Boolean): Int {
        var index = start
        while (index < end && predicate(text[index])) index++
        return index
    }

    private fun lineEnd(start: Int): Int = skipWhile(start) { it != '\n' && it != '\r' }

    private fun blockCommentEnd(start: Int): Int {
        var index = start + 2
        while (index + 1 < end) {
            if (text[index] == '*' && text[index + 1] == '/') return index + 2
            index++
        }
        return end
    }

    private fun isLineStart(start: Int): Boolean {
        var index = start - 1
        while (index >= 0 && (text[index] == ' ' || text[index] == '\t')) index--
        return index < 0 || text[index] == '\n' || text[index] == '\r'
    }

    private fun isIdentifierStart(c: Char): Boolean = c == '_' || c.isLetter()

    private fun identifierEnd(start: Int): Int = skipWhile(start) { it == '_' || it.isLetterOrDigit() }

    private fun numberEnd(start: Int): Int {
        var index = start
        if (text[index] == '0' && peek(index + 1)?.lowercaseChar().let { it == 'x' || it == 'b' }) index += 2
        return skipWhile(index) { it.isLetterOrDigit() || it == '_' || it == '.' }.let { stop ->
            // "1.ToString()": a dot followed by a letter is member access, not a fraction.
            val dot = text.subSequence(index, stop).indexOf('.')
            if (dot >= 0 && peek(index + dot + 1)?.isDigit() != true) index + dot else stop
        }
    }

    private fun characterEnd(start: Int): Int {
        var index = start + 1
        while (index < end) {
            when (text[index]) {
                '\\' -> index += 2
                '\'' -> return index + 1
                '\n', '\r' -> return index
                else -> index++
            }
        }
        return end
    }

    /** Whether a string literal starts at [start]: `"`, or `$`/`@` prefixes followed by `"`. */
    private fun isStringStart(start: Int): Boolean {
        var index = start
        while (index < end && (text[index] == '$' || text[index] == '@')) index++
        return index < end && text[index] == '"' && (index == start || index - start <= MAX_PREFIX)
    }

    private fun stringEnd(start: Int): Int {
        var index = start
        var dollars = 0
        var verbatim = false
        while (text[index] == '$' || text[index] == '@') {
            if (text[index] == '$') dollars++ else verbatim = true
            index++
        }
        val quotes = skipWhile(index) { it == '"' } - index
        val stop = when {
            verbatim -> verbatimEnd(index + 1, dollars > 0)

            quotes >= 3 -> rawStringEnd(index, quotes, dollars)

            quotes == 2 -> index + 2

            // "" is an empty string
            else -> regularEnd(index + 1, dollars > 0)
        }
        // A UTF-8 string literal: "..."u8.
        return if (peek(stop) == 'u' && peek(stop + 1) == '8') stop + 2 else stop
    }

    private fun regularEnd(start: Int, interpolated: Boolean): Int {
        var index = start
        while (index < end) {
            when (text[index]) {
                '\\' -> index += 2

                '"' -> return index + 1

                '\n', '\r' -> return index

                '{' -> index = when {
                    !interpolated -> index + 1
                    peek(index + 1) == '{' -> index + 2
                    else -> holeEnd(index + 1)
                }

                else -> index++
            }
        }
        return end
    }

    private fun verbatimEnd(start: Int, interpolated: Boolean): Int {
        var index = start
        while (index < end) {
            when (text[index]) {
                '"' -> if (peek(index + 1) == '"') index += 2 else return index + 1

                '{' -> index = when {
                    !interpolated -> index + 1
                    peek(index + 1) == '{' -> index + 2
                    else -> holeEnd(index + 1)
                }

                else -> index++
            }
        }
        return end
    }

    private fun rawStringEnd(start: Int, quotes: Int, dollars: Int): Int {
        var index = start + quotes
        while (index < end) {
            if (text[index] == '"') {
                val run = skipWhile(index) { it == '"' } - index
                if (run >= quotes) return index + run
                index += run
            } else if (dollars > 0 && text[index] == '{') {
                val run = skipWhile(index) { it == '{' } - index
                index = if (run >= dollars) holeEnd(index + run) else index + run
            } else {
                index++
            }
        }
        return end
    }

    /** The end of an interpolation hole that starts after its `{`: braces nest, strings inside are skipped. */
    private fun holeEnd(start: Int): Int {
        // A hostile file can nest strings in holes without end; past this depth the rest of the text is one token.
        if (holeDepth >= MAX_HOLE_DEPTH) return end
        holeDepth++
        try {
            return braceEnd(start)
        } finally {
            holeDepth--
        }
    }

    private fun braceEnd(start: Int): Int {
        var depth = 1
        var index = start
        while (index < end) {
            val c = text[index]
            when {
                c == '{' -> {
                    depth++
                    index++
                }

                c == '}' -> {
                    depth--
                    index++
                    if (depth == 0) return index
                }

                isStringStart(index) -> index = stringEnd(index)

                c == '\'' -> index = characterEnd(index)

                c == '\n' || c == '\r' -> index++

                else -> index++
            }
        }
        return end
    }

    companion object {
        private const val OPERATOR_CHARS = "+-*/%&|^!~=<>?:"

        /** `$$$@"` at most: more prefix characters than that is not a string start. */
        private const val MAX_PREFIX = 8

        private const val MAX_HOLE_DEPTH = 32
    }
}
