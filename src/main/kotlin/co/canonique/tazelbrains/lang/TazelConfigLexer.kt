// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.lang

import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType

/**
 * The lexer of Tazel's configuration files, after Tazel's `CustomLexer`, and after `ConfigurationParser` and
 * `ConditionReader` for the rest of a directive's line. Strings have no escapes and may span lines; a directive is a
 * `.` and a letter with only whitespace before it on its line.
 */
class TazelConfigLexer : TazelTextLexer() {
    private val tokens = TazelTextTokens.CONFIG

    // The state is a mode, doubled, plus 1 once the line holds something: then a '.' starts no directive.
    override fun scan(from: Int, state: Int): Token {
        val mode = state shr 1
        val c = at(from)
        if (isSpace(c)) {
            val end = skip(from, ::isSpace)
            // A new line ends the line of a directive.
            val next = if ('\n' !in text(from, end)) state else (if (mode >= CONDITION) KEY else mode) shl 1
            return Token(TokenType.WHITE_SPACE, end, next)
        }
        val midLine = state and 1
        if (mode >= CONDITION) return directiveLine(from, mode)
        fun token(type: IElementType, end: Int, next: Int = mode) = Token(type, end, next shl 1 or 1)
        return when {
            c == '.' && midLine == 0 && isAsciiLetter(at(from + 1)) -> directive(from)

            c == '<' && at(from + 1) == '#' -> token(tokens.blockComment, commentEnd(from))

            c == '#' -> token(tokens.lineComment, lineEnd(from))

            isQuote(c) -> {
                val closing = skip(from + 1) { it != c }
                token(tokens.string, minOf(closing + 1, length))
            }

            c == '<' -> placeholder(from, mode)

            isNameCharacter(c) -> {
                val end = skip(from, ::isNameCharacter)
                token(nameType(text(from, end), mode, at(end)), end)
            }

            c == ':' -> token(tokens.colon, from + 1, VALUE)

            c == ';' -> token(tokens.semicolon, from + 1, KEY)

            c == '(' -> token(tokens.leftParenthesis, from + 1)

            c == ')' -> token(tokens.rightParenthesis, from + 1)

            c == '[' -> token(tokens.leftBracket, from + 1)

            c == ']' -> token(tokens.rightBracket, from + 1)

            else -> token(TokenType.BAD_CHARACTER, characterEnd(from))
        }
    }

    private fun nameType(word: String, mode: Int, next: Char) = when {
        mode == KEY -> tokens.key

        // The words options take, and the s of s("a shell line").
        word == "true" || word == "false" || (word == "s" && next == '(') -> tokens.keyword

        word.all { it in '0'..'9' } -> tokens.number

        else -> tokens.name
    }

    private fun placeholder(from: Int, mode: Int): Token {
        val end = skip(from + 1) { it != '>' && !isSpace(it) }
        val next = mode shl 1 or 1
        if (at(end) != '>') return Token(TokenType.BAD_CHARACTER, end, next)
        val type = if (isArgument(text(from + 1, end))) tokens.placeholder else TokenType.BAD_CHARACTER
        return Token(type, end + 1, next)
    }

    private fun directive(from: Int): Token {
        val end = skip(from + 1, ::isAsciiLetter)
        val mode = when (text(from + 1, end)) {
            "if", "elif" -> CONDITION
            "include", "import" -> PATH
            else -> REST
        }
        return Token(tokens.directive, end, mode shl 1 or 1)
    }

    // What stands after the word of a directive: a '#' outside a string starts a comment, "<#" too.
    private fun directiveLine(from: Int, mode: Int): Token {
        fun token(type: IElementType, end: Int) = Token(type, end, mode shl 1 or 1)
        val c = at(from)
        return when {
            c == '#' -> token(tokens.lineComment, lineEnd(from))

            isQuote(c) -> {
                val closing = skip(from + 1) { it != c && it != '\n' }
                token(tokens.string, if (at(closing) == c && closing < length) closing + 1 else closing)
            }

            mode == PATH -> {
                if (c == '<') {
                    val closing = skip(from + 1) { it != '>' && it != '#' && it != '\n' }
                    if (at(closing) == '>') return token(tokens.string, closing + 1)
                    token(TokenType.BAD_CHARACTER, closing)
                } else {
                    token(TokenType.BAD_CHARACTER, skip(from + 1) { !isSpace(it) && it != '#' && !isQuote(it) })
                }
            }

            isWordCharacter(c) -> {
                val end = skip(from, ::isWordCharacter)
                val word = text(from, end)
                val known = if (mode == CONDITION) word in CONDITION_WORDS else word == "once"
                token(if (known) tokens.keyword else tokens.name, end)
            }

            mode != CONDITION -> token(TokenType.BAD_CHARACTER, characterEnd(from))

            startsWith(from, "==") || startsWith(from, "!=") || startsWith(from, "&&") || startsWith(from, "||") ->
                token(tokens.operator, from + 2)

            c == '!' -> token(tokens.operator, from + 1)

            c == '.' -> token(tokens.dot, from + 1)

            c == '(' -> token(tokens.leftParenthesis, from + 1)

            c == ')' -> token(tokens.rightParenthesis, from + 1)

            else -> token(TokenType.BAD_CHARACTER, characterEnd(from))
        }
    }

    private fun lineEnd(from: Int): Int = skip(from) { it != '\n' }

    private companion object {
        const val KEY = 0
        const val VALUE = 1
        const val CONDITION = 2
        const val PATH = 3
        const val REST = 4

        /** The most arguments a custom command of Tazel takes. */
        const val MAX_ARGUMENTS = 191

        val CONDITION_WORDS = setOf("true", "false", "host_system", "target_system", "defined", "env")

        // As .NET's char.IsWhiteSpace, which Tazel asks: Java's counts U+001C to U+001F and leaves U+0085 out.
        fun isSpace(c: Char): Boolean = (c.isWhitespace() && c !in '\u001C'..'\u001F') || c == '\u0085'

        fun isNameCharacter(c: Char): Boolean = c.isLetterOrDigit() || c == '-' || c == '_' || c == '.'

        fun isWordCharacter(c: Char): Boolean = isAsciiLetter(c) || c in '0'..'9' || c == '_'

        /** `*`, or a number from 1 to [MAX_ARGUMENTS] without a zero in front. */
        fun isArgument(value: String): Boolean = value == "*" ||
            (value.length in 1..3 && value[0] != '0' && value.all { it in '0'..'9' } && value.toInt() <= MAX_ARGUMENTS)
    }
}
