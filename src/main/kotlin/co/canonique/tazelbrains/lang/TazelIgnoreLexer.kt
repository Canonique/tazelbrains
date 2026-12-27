// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.lang

import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType

/**
 * The lexer of `.tazelignore`, after Tazel's `IgnoreFile` and `Gitignore`: one rule a line. A `#` starts a comment only
 * as the first character; `pragma:once`, `include:`, `import:`, `regex:` and `!regex:` start a line that is not a
 * gitignore pattern. Spaces at the end of a line are no part of a pattern unless a backslash keeps them.
 */
class TazelIgnoreLexer : TazelTextLexer() {
    private val tokens = TazelTextTokens.IGNORE

    // The line of the last token: its end, and its end without the spaces.
    private var lineStart = 0
    private var lineEnd = -1
    private var trimmedEnd = 0

    override fun reset() {
        lineStart = 0
        lineEnd = -1
    }

    override fun scan(from: Int, state: Int): Token {
        if (isLineBreak(from)) {
            var end = from
            while (end < length && isLineBreak(end)) end++
            return Token(TokenType.WHITE_SPACE, end, LINE_START)
        }
        if (from !in lineStart..<lineEnd) measure(from)
        return when (state) {
            LINE_START -> firstToken(from)
            INCLUDE -> Token(if (isPath(from)) tokens.string else TokenType.BAD_CHARACTER, lineEnd, PATTERN)
            REGEX -> Token(tokens.regex, lineEnd, PATTERN)
            else -> pattern(from)
        }
    }

    private fun isLineBreak(index: Int): Boolean = at(index) == '\n' || (at(index) == '\r' && at(index + 1) == '\n')

    private fun measure(from: Int) {
        var end = from
        while (end < length && !isLineBreak(end)) end++
        var trimmed = end
        while (trimmed > from && at(trimmed - 1) == ' ') trimmed--
        lineStart = from
        lineEnd = end
        trimmedEnd = trimmed
    }

    private fun firstToken(from: Int): Token = when {
        at(from) == '#' -> Token(tokens.lineComment, lineEnd, PATTERN)

        startsWith(from, "pragma:") -> {
            val once = lineEnd - from == "pragma:once".length && startsWith(from, "pragma:once")
            Token(if (once) tokens.keyword else TokenType.BAD_CHARACTER, lineEnd, PATTERN)
        }

        startsWith(from, "include:") -> Token(tokens.keyword, from + "include:".length, INCLUDE)

        startsWith(from, "import:") -> Token(tokens.keyword, from + "import:".length, INCLUDE)

        startsWith(from, "regex:") -> Token(tokens.keyword, from + "regex:".length, REGEX)

        startsWith(from, "!regex:") -> Token(tokens.keyword, from + "!regex:".length, REGEX)

        at(from) == '!' -> Token(tokens.operator, from + 1, PATTERN)

        else -> pattern(from)
    }

    // "file" or <file>, and nothing after it.
    private fun isPath(from: Int): Boolean {
        val closing = when (at(from)) {
            '"' -> '"'
            '<' -> '>'
            else -> return false
        }
        return lineEnd - from > 2 && at(lineEnd - 1) == closing
    }

    private fun pattern(from: Int): Token {
        fun token(type: IElementType, end: Int) = Token(type, end, PATTERN)
        if (from >= trimmedEnd) return token(TokenType.WHITE_SPACE, lineEnd)
        return when (at(from)) {
            // A backslash keeps a space at the end of a line too. Before '/' it is only itself: Tazel splits there.
            '\\' -> if (from + 1 < lineEnd && at(from + 1) != '/') {
                token(tokens.escape, characterEnd(from + 1))
            } else {
                token(tokens.string, from + 1)
            }

            '/' -> token(tokens.operator, from + 1)

            '*' -> token(tokens.wildcard, skip(from) { it == '*' })

            '?' -> token(tokens.wildcard, from + 1)

            '[' -> classEnd(from)?.let { token(tokens.wildcard, it) } ?: token(tokens.string, from + 1)

            else -> {
                var end = from + 1
                while (end < trimmedEnd && at(end) !in SPECIAL) end++
                token(tokens.string, end)
            }
        }
    }

    // After the ']' of a class at [from], or null when it has none and the '[' is itself.
    private fun classEnd(from: Int): Int? {
        var index = from + 1
        if (at(index) == '!' || at(index) == '^') index++
        var first = true
        val stop = minOf(trimmedEnd, from + MAX_CLASS)
        while (index < stop && at(index) != '/') {
            if (at(index) == ']' && !first) return index + 1
            if (at(index) == '\\' && index + 1 < stop && at(index + 1) != '/') index++
            first = false
            index++
        }
        return null
    }

    private companion object {
        const val LINE_START = 0
        const val PATTERN = 1
        const val INCLUDE = 2
        const val REGEX = 3

        const val SPECIAL = "\\/*?["

        // Looking for ']' is bounded, so a line of '[' costs no more than its length times this.
        const val MAX_CLASS = 256
    }
}
