// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.lang

import com.intellij.lang.BracePair
import com.intellij.lang.Commenter
import com.intellij.lang.PairedBraceMatcher
import com.intellij.lexer.Lexer
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.openapi.editor.HighlighterColors
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.editor.colors.TextAttributesKey.createTextAttributesKey
import com.intellij.openapi.fileTypes.SyntaxHighlighter
import com.intellij.openapi.fileTypes.SyntaxHighlighterBase
import com.intellij.openapi.fileTypes.SyntaxHighlighterFactory
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFile
import com.intellij.psi.tree.IElementType

/** Colours of project files, keyed to the default language colours so every scheme has them. */
object TazelScriptColors {
    val KEYWORD = createTextAttributesKey("TAZEL_KEYWORD", DefaultLanguageHighlighterColors.KEYWORD)
    val STRING = createTextAttributesKey("TAZEL_STRING", DefaultLanguageHighlighterColors.STRING)
    val NUMBER = createTextAttributesKey("TAZEL_NUMBER", DefaultLanguageHighlighterColors.NUMBER)
    val LINE_COMMENT = createTextAttributesKey("TAZEL_LINE_COMMENT", DefaultLanguageHighlighterColors.LINE_COMMENT)
    val BLOCK_COMMENT = createTextAttributesKey("TAZEL_BLOCK_COMMENT", DefaultLanguageHighlighterColors.BLOCK_COMMENT)
    val DIRECTIVE = createTextAttributesKey("TAZEL_DIRECTIVE", DefaultLanguageHighlighterColors.METADATA)
    val PARENTHESES = createTextAttributesKey("TAZEL_PARENTHESES", DefaultLanguageHighlighterColors.PARENTHESES)
    val BRACES = createTextAttributesKey("TAZEL_BRACES", DefaultLanguageHighlighterColors.BRACES)
    val BRACKETS = createTextAttributesKey("TAZEL_BRACKETS", DefaultLanguageHighlighterColors.BRACKETS)
    val DOT = createTextAttributesKey("TAZEL_DOT", DefaultLanguageHighlighterColors.DOT)
    val COMMA = createTextAttributesKey("TAZEL_COMMA", DefaultLanguageHighlighterColors.COMMA)
    val SEMICOLON = createTextAttributesKey("TAZEL_SEMICOLON", DefaultLanguageHighlighterColors.SEMICOLON)
    val OPERATOR = createTextAttributesKey("TAZEL_OPERATOR", DefaultLanguageHighlighterColors.OPERATION_SIGN)
    val BAD_CHARACTER = createTextAttributesKey("TAZEL_BAD_CHARACTER", HighlighterColors.BAD_CHARACTER)
}

/** Lexer-based highlighting. */
class TazelScriptHighlighter : SyntaxHighlighterBase() {
    override fun getHighlightingLexer(): Lexer = TazelScriptLexer()

    override fun getTokenHighlights(tokenType: IElementType): Array<TextAttributesKey> = pack(
        when (tokenType) {
            TazelTokenTypes.KEYWORD -> TazelScriptColors.KEYWORD
            TazelTokenTypes.STRING, TazelTokenTypes.CHARACTER -> TazelScriptColors.STRING
            TazelTokenTypes.NUMBER -> TazelScriptColors.NUMBER
            TazelTokenTypes.LINE_COMMENT -> TazelScriptColors.LINE_COMMENT
            TazelTokenTypes.BLOCK_COMMENT -> TazelScriptColors.BLOCK_COMMENT
            TazelTokenTypes.DIRECTIVE -> TazelScriptColors.DIRECTIVE
            TazelTokenTypes.LPAREN, TazelTokenTypes.RPAREN -> TazelScriptColors.PARENTHESES
            TazelTokenTypes.LBRACE, TazelTokenTypes.RBRACE -> TazelScriptColors.BRACES
            TazelTokenTypes.LBRACKET, TazelTokenTypes.RBRACKET -> TazelScriptColors.BRACKETS
            TazelTokenTypes.DOT -> TazelScriptColors.DOT
            TazelTokenTypes.COMMA -> TazelScriptColors.COMMA
            TazelTokenTypes.SEMICOLON -> TazelScriptColors.SEMICOLON
            TazelTokenTypes.OPERATOR -> TazelScriptColors.OPERATOR
            TazelTokenTypes.BAD_CHARACTER -> TazelScriptColors.BAD_CHARACTER
            else -> null
        },
    )
}

/** Gives the IDE [TazelScriptHighlighter]. */
class TazelScriptHighlighterFactory : SyntaxHighlighterFactory() {
    override fun getSyntaxHighlighter(project: Project?, virtualFile: VirtualFile?): SyntaxHighlighter =
        TazelScriptHighlighter()
}

/** `//` and `/* */`, for Comment with Line Comment / Block Comment. */
class TazelScriptCommenter : Commenter {
    override fun getLineCommentPrefix(): String = "//"

    override fun getBlockCommentPrefix(): String = "/*"

    override fun getBlockCommentSuffix(): String = "*/"

    override fun getCommentedBlockCommentPrefix(): String? = null

    override fun getCommentedBlockCommentSuffix(): String? = null
}

/** Matches `()`, `[]` and `{}`. */
class TazelScriptBraceMatcher : PairedBraceMatcher {
    override fun getPairs(): Array<BracePair> = PAIRS

    override fun isPairedBracesAllowedBeforeType(lbraceType: IElementType, contextType: IElementType?): Boolean = true

    override fun getCodeConstructStart(file: PsiFile?, openingBraceOffset: Int): Int = openingBraceOffset

    private companion object {
        val PAIRS = arrayOf(
            BracePair(TazelTokenTypes.LPAREN, TazelTokenTypes.RPAREN, false),
            BracePair(TazelTokenTypes.LBRACKET, TazelTokenTypes.RBRACKET, false),
            BracePair(TazelTokenTypes.LBRACE, TazelTokenTypes.RBRACE, true),
        )
    }
}
