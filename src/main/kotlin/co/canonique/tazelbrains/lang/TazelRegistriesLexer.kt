// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.lang

import com.intellij.psi.TokenType

/**
 * The lexer of `tazel_registries.txt`, after `RegistryLexer` in Tazel's `TazelRegistries.cs`: entries of a priority, a
 * dot and a name, with a quoted address on an indented line. Strings end with their line and have no escapes; only
 * spaces, tabs and line breaks are whitespace.
 */
class TazelRegistriesLexer : TazelTextLexer() {
    private val tokens = TazelTextTokens.REGISTRIES

    override fun scan(from: Int, state: Int): Token {
        val c = at(from)
        return when {
            isBlank(c) -> Token(TokenType.WHITE_SPACE, skip(from, ::isBlank), 0)

            c == '<' && at(from + 1) == '#' -> Token(tokens.blockComment, commentEnd(from), 0)

            c == '#' -> Token(tokens.lineComment, skip(from) { !isLineBreak(it) }, 0)

            c == '.' -> Token(tokens.dot, from + 1, 0)

            isQuote(c) -> {
                val closing = skip(from + 1) { it != c && !isLineBreak(it) }
                Token(tokens.string, if (at(closing) == c && closing < length) closing + 1 else closing, 0)
            }

            c in '0'..'9' -> Token(tokens.number, skip(from) { it in '0'..'9' }, 0)

            isAsciiLetter(c) || c == '_' -> {
                val end = skip(from) { isAsciiLetter(it) || it in '0'..'9' || it == '-' || it == '_' }
                Token(if (text(from, end) == "portal-modules") tokens.keyword else tokens.key, end, 0)
            }

            else -> Token(TokenType.BAD_CHARACTER, characterEnd(from), 0)
        }
    }

    private companion object {
        fun isLineBreak(c: Char): Boolean = c == '\n' || c == '\r'

        fun isBlank(c: Char): Boolean = c == ' ' || c == '\t' || isLineBreak(c)
    }
}
