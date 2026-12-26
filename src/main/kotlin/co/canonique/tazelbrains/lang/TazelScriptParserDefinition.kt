// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.lang

import com.intellij.extapi.psi.ASTWrapperPsiElement
import com.intellij.lang.ASTNode
import com.intellij.lang.ParserDefinition
import com.intellij.lang.PsiBuilder
import com.intellij.lang.PsiParser
import com.intellij.lexer.Lexer
import com.intellij.openapi.project.Project
import com.intellij.psi.FileViewProvider
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.tree.IElementType
import com.intellij.psi.tree.IFileElementType
import com.intellij.psi.tree.TokenSet

/**
 * A flat tree: the file holds its tokens. The C# language server owns the real syntax; this tree only gives the IDE
 * leaves to hang highlighting, brace matching and run markers on.
 */
class TazelScriptParserDefinition : ParserDefinition {
    override fun createLexer(project: Project?): Lexer = TazelScriptLexer()

    override fun createParser(project: Project?): PsiParser = PsiParser { root: IElementType, builder: PsiBuilder ->
        val marker = builder.mark()
        while (!builder.eof()) builder.advanceLexer()
        marker.done(root)
        builder.treeBuilt
    }

    override fun getFileNodeType(): IFileElementType = FILE

    override fun getCommentTokens(): TokenSet = TazelTokenTypes.COMMENTS

    override fun getStringLiteralElements(): TokenSet = TazelTokenTypes.STRINGS

    override fun getWhitespaceTokens(): TokenSet = TazelTokenTypes.WHITESPACES

    override fun createElement(node: ASTNode): PsiElement = ASTWrapperPsiElement(node)

    override fun createFile(viewProvider: FileViewProvider): PsiFile = TazelScriptFile(viewProvider)

    companion object {
        @JvmField
        val FILE = IFileElementType(TazelScriptLanguage)
    }
}
