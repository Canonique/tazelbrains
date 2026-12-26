// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.lang

import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType
import com.intellij.psi.tree.TokenSet

/** A token of a project file. */
class TazelTokenType(debugName: String) : IElementType(debugName, TazelScriptLanguage) {
    override fun toString(): String = "TazelTokenType." + super.toString()
}

/** The tokens of [TazelScriptLexer]: enough of C# for highlighting and for finding target declarations. */
object TazelTokenTypes {
    @JvmField val LINE_COMMENT = TazelTokenType("LINE_COMMENT")

    @JvmField val BLOCK_COMMENT = TazelTokenType("BLOCK_COMMENT")

    /** A preprocessor or script directive line: `#r`, `#load`, `#if`, `#nullable`, ... */
    @JvmField val DIRECTIVE = TazelTokenType("DIRECTIVE")

    @JvmField val STRING = TazelTokenType("STRING")

    @JvmField val CHARACTER = TazelTokenType("CHARACTER")

    @JvmField val NUMBER = TazelTokenType("NUMBER")

    @JvmField val IDENTIFIER = TazelTokenType("IDENTIFIER")

    @JvmField val KEYWORD = TazelTokenType("KEYWORD")

    @JvmField val LPAREN = TazelTokenType("LPAREN")

    @JvmField val RPAREN = TazelTokenType("RPAREN")

    @JvmField val LBRACE = TazelTokenType("LBRACE")

    @JvmField val RBRACE = TazelTokenType("RBRACE")

    @JvmField val LBRACKET = TazelTokenType("LBRACKET")

    @JvmField val RBRACKET = TazelTokenType("RBRACKET")

    @JvmField val DOT = TazelTokenType("DOT")

    @JvmField val COMMA = TazelTokenType("COMMA")

    @JvmField val SEMICOLON = TazelTokenType("SEMICOLON")

    @JvmField val OPERATOR = TazelTokenType("OPERATOR")

    @JvmField val WHITE_SPACE: IElementType = TokenType.WHITE_SPACE

    @JvmField val BAD_CHARACTER: IElementType = TokenType.BAD_CHARACTER

    @JvmField val COMMENTS = TokenSet.create(LINE_COMMENT, BLOCK_COMMENT)

    @JvmField val STRINGS = TokenSet.create(STRING, CHARACTER)

    @JvmField val WHITESPACES = TokenSet.create(WHITE_SPACE)

    /**
     * The reserved C# keywords and the contextual ones that are rarely names; `value`, `get`, `set` and the like are
     * left out because a lexer cannot tell when they are keywords.
     */
    val KEYWORDS: Set<String> = setOf(
        "abstract", "as", "base", "bool", "break", "byte", "case", "catch", "char", "checked", "class", "const",
        "continue", "decimal", "default", "delegate", "do", "double", "else", "enum", "event", "explicit", "extern",
        "false", "finally", "fixed", "float", "for", "foreach", "goto", "if", "implicit", "in", "int", "interface",
        "internal", "is", "lock", "long", "namespace", "new", "null", "object", "operator", "out", "override",
        "params", "private", "protected", "public", "readonly", "ref", "return", "sbyte", "sealed", "short",
        "sizeof", "stackalloc", "static", "string", "struct", "switch", "this", "throw", "true", "try", "typeof",
        "uint", "ulong", "unchecked", "unsafe", "ushort", "using", "virtual", "void", "volatile", "while",
        "async", "await", "dynamic", "nameof", "record", "var", "yield",
    )
}
