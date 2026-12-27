// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.lang

import com.intellij.codeInsight.editorActions.SimpleTokenSetQuoteHandler
import com.intellij.lang.BracePair
import com.intellij.lang.Commenter
import com.intellij.lang.PairedBraceMatcher
import com.intellij.lexer.Lexer
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.editor.colors.TextAttributesKey.createTextAttributesKey
import com.intellij.openapi.fileTypes.SyntaxHighlighter
import com.intellij.openapi.fileTypes.SyntaxHighlighterBase
import com.intellij.openapi.fileTypes.SyntaxHighlighterFactory
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFile
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType

/** The colours of the text files that project files have no key for. */
object TazelTextColors {
    val KEY = createTextAttributesKey("TAZEL_KEY", DefaultLanguageHighlighterColors.INSTANCE_FIELD)
    val PLACEHOLDER = createTextAttributesKey("TAZEL_PLACEHOLDER", DefaultLanguageHighlighterColors.PARAMETER)
    val WILDCARD = createTextAttributesKey("TAZEL_WILDCARD", DefaultLanguageHighlighterColors.KEYWORD)
    val ESCAPE = createTextAttributesKey("TAZEL_ESCAPE", DefaultLanguageHighlighterColors.VALID_STRING_ESCAPE)
}

/** Lexer-based highlighting of one syntax. */
class TazelTextHighlighter(private val tokens: TazelTextTokens, private val lexer: () -> Lexer) :
    SyntaxHighlighterBase() {
    override fun getHighlightingLexer(): Lexer = lexer()

    override fun getTokenHighlights(tokenType: IElementType): Array<TextAttributesKey> = pack(
        when (tokenType) {
            tokens.lineComment -> TazelScriptColors.LINE_COMMENT
            tokens.blockComment -> TazelScriptColors.BLOCK_COMMENT
            tokens.string, tokens.regex -> TazelScriptColors.STRING
            tokens.placeholder -> TazelTextColors.PLACEHOLDER
            tokens.directive -> TazelScriptColors.DIRECTIVE
            tokens.key -> TazelTextColors.KEY
            tokens.keyword -> TazelScriptColors.KEYWORD
            tokens.number -> TazelScriptColors.NUMBER
            tokens.colon, tokens.operator -> TazelScriptColors.OPERATOR
            tokens.semicolon -> TazelScriptColors.SEMICOLON
            tokens.dot -> TazelScriptColors.DOT
            tokens.leftParenthesis, tokens.rightParenthesis -> TazelScriptColors.PARENTHESES
            tokens.leftBracket, tokens.rightBracket -> TazelScriptColors.BRACKETS
            tokens.wildcard -> TazelTextColors.WILDCARD
            tokens.escape -> TazelTextColors.ESCAPE
            TokenType.BAD_CHARACTER -> TazelScriptColors.BAD_CHARACTER
            else -> null
        },
    )
}

/** Gives the IDE the highlighter of one syntax. */
abstract class TazelTextHighlighterFactory(private val tokens: TazelTextTokens, private val lexer: () -> Lexer) :
    SyntaxHighlighterFactory() {
    override fun getSyntaxHighlighter(project: Project?, virtualFile: VirtualFile?): SyntaxHighlighter =
        TazelTextHighlighter(tokens, lexer)
}

class TazelConfigHighlighterFactory : TazelTextHighlighterFactory(TazelTextTokens.CONFIG, ::TazelConfigLexer)

class TazelRegistriesHighlighterFactory :
    TazelTextHighlighterFactory(TazelTextTokens.REGISTRIES, ::TazelRegistriesLexer)

class TazelIgnoreHighlighterFactory : TazelTextHighlighterFactory(TazelTextTokens.IGNORE, ::TazelIgnoreLexer)

/** `#` and `<# #>`, of configuration and registries files. */
class TazelTextCommenter : Commenter {
    override fun getLineCommentPrefix(): String = "#"

    override fun getBlockCommentPrefix(): String = "<#"

    override fun getBlockCommentSuffix(): String = "#>"

    override fun getCommentedBlockCommentPrefix(): String? = null

    override fun getCommentedBlockCommentSuffix(): String? = null
}

/** `#`, the only comment of `.tazelignore`. */
class TazelIgnoreCommenter : Commenter {
    override fun getLineCommentPrefix(): String = "#"

    override fun getBlockCommentPrefix(): String? = null

    override fun getBlockCommentSuffix(): String? = null

    override fun getCommentedBlockCommentPrefix(): String? = null

    override fun getCommentedBlockCommentSuffix(): String? = null
}

/** Matches `()` and `[]` of configuration files. */
class TazelConfigBraceMatcher : PairedBraceMatcher {
    override fun getPairs(): Array<BracePair> = PAIRS

    override fun isPairedBracesAllowedBeforeType(lbraceType: IElementType, contextType: IElementType?): Boolean = true

    override fun getCodeConstructStart(file: PsiFile?, openingBraceOffset: Int): Int = openingBraceOffset

    private companion object {
        val PAIRS = with(TazelTextTokens.CONFIG) {
            arrayOf(
                BracePair(leftParenthesis, rightParenthesis, false),
                BracePair(leftBracket, rightBracket, false),
            )
        }
    }
}

/** Closes quotes as they are typed. */
class TazelConfigQuoteHandler : SimpleTokenSetQuoteHandler(TazelTextTokens.CONFIG.string)

/** Closes quotes as they are typed. */
class TazelRegistriesQuoteHandler : SimpleTokenSetQuoteHandler(TazelTextTokens.REGISTRIES.string)
