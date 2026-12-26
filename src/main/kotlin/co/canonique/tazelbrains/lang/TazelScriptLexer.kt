// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.lang

import com.intellij.lexer.LexerBase
import com.intellij.psi.tree.IElementType

/** The IDE's lexer for project files, over [CSharpScanner]. Always in state 0 between tokens. */
class TazelScriptLexer : LexerBase() {
    private var buffer: CharSequence = ""
    private var bufferEnd = 0
    private var tokenStart = 0
    private var tokenEnd = 0
    private var tokenType: IElementType? = null
    private var scanner = CSharpScanner("")

    override fun start(buffer: CharSequence, startOffset: Int, endOffset: Int, initialState: Int) {
        this.buffer = buffer
        bufferEnd = endOffset
        scanner = CSharpScanner(buffer, endOffset)
        tokenEnd = startOffset
        locate()
    }

    override fun getState(): Int = 0

    override fun getTokenType(): IElementType? = tokenType

    override fun getTokenStart(): Int = tokenStart

    override fun getTokenEnd(): Int = tokenEnd

    override fun advance() = locate()

    override fun getBufferSequence(): CharSequence = buffer

    override fun getBufferEnd(): Int = bufferEnd

    private fun locate() {
        tokenStart = tokenEnd
        if (tokenStart >= bufferEnd) {
            tokenType = null
            return
        }
        val (kind, stop) = scanner.scan(tokenStart)
        tokenEnd = stop.coerceIn(tokenStart + 1, bufferEnd)
        tokenType = elementTypeOf(kind)
    }

    companion object {
        /** The element type of a scanner token. */
        fun elementTypeOf(kind: CsToken): IElementType = when (kind) {
            CsToken.WHITE_SPACE -> TazelTokenTypes.WHITE_SPACE
            CsToken.LINE_COMMENT -> TazelTokenTypes.LINE_COMMENT
            CsToken.BLOCK_COMMENT -> TazelTokenTypes.BLOCK_COMMENT
            CsToken.DIRECTIVE -> TazelTokenTypes.DIRECTIVE
            CsToken.STRING -> TazelTokenTypes.STRING
            CsToken.CHARACTER -> TazelTokenTypes.CHARACTER
            CsToken.NUMBER -> TazelTokenTypes.NUMBER
            CsToken.IDENTIFIER -> TazelTokenTypes.IDENTIFIER
            CsToken.KEYWORD -> TazelTokenTypes.KEYWORD
            CsToken.LPAREN -> TazelTokenTypes.LPAREN
            CsToken.RPAREN -> TazelTokenTypes.RPAREN
            CsToken.LBRACE -> TazelTokenTypes.LBRACE
            CsToken.RBRACE -> TazelTokenTypes.RBRACE
            CsToken.LBRACKET -> TazelTokenTypes.LBRACKET
            CsToken.RBRACKET -> TazelTokenTypes.RBRACKET
            CsToken.DOT -> TazelTokenTypes.DOT
            CsToken.COMMA -> TazelTokenTypes.COMMA
            CsToken.SEMICOLON -> TazelTokenTypes.SEMICOLON
            CsToken.OPERATOR -> TazelTokenTypes.OPERATOR
            CsToken.BAD_CHARACTER -> TazelTokenTypes.BAD_CHARACTER
        }
    }
}
