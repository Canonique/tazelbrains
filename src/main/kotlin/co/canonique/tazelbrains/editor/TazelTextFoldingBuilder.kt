// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.editor

import co.canonique.tazelbrains.lang.TazelTextPsiFile
import com.intellij.lang.ASTNode
import com.intellij.lang.folding.FoldingBuilderEx
import com.intellij.lang.folding.FoldingDescriptor
import com.intellij.openapi.editor.Document
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.TokenType

/** Folds `.if` ... `.end`, brackets that span lines, block comments and runs of line comments in the text files. */
class TazelTextFoldingBuilder :
    FoldingBuilderEx(),
    DumbAware {
    override fun buildFoldRegions(root: PsiElement, document: Document, quick: Boolean): Array<FoldingDescriptor> {
        val tokens = (root as? TazelTextPsiFile)?.type?.tokens ?: return emptyArray()
        val regions = ArrayList<FoldingDescriptor>()
        val brackets = ArrayList<ASTNode>()
        val conditions = ArrayList<ASTNode>()
        var comments: ASTNode? = null
        var lastComment: ASTNode? = null

        fun fold(node: ASTNode, start: Int, end: Int, placeholder: String) {
            if (document.getLineNumber(start) < document.getLineNumber(end)) {
                regions.add(FoldingDescriptor(node, TextRange(start, end), null, placeholder))
            }
        }

        fun endComments() {
            val first = comments
            val last = lastComment
            if (first != null && last != null) {
                fold(first, first.startOffset, last.startOffset + last.textLength, "#...")
            }
            comments = null
            lastComment = null
        }

        // The brackets still open inside a folded pair are dropped with it.
        fun close(node: ASTNode, opening: Any) {
            val index = brackets.indexOfLast { it.elementType == opening }
            if (index < 0) return
            val start = brackets[index]
            fold(start, start.startOffset, node.startOffset + node.textLength, start.text + "..." + node.text)
            while (brackets.size > index) brackets.removeAt(brackets.lastIndex)
        }

        var node = root.node.firstChildNode
        while (node != null) {
            val type = node.elementType
            if (type == tokens.lineComment) {
                if (comments == null) comments = node
                lastComment = node
            } else if (type == TokenType.WHITE_SPACE) {
                // A blank line ends a run of comments.
                if (node.chars.count { it == '\n' } > 1) endComments()
            } else {
                endComments()
                when (type) {
                    tokens.leftParenthesis, tokens.leftBracket -> brackets.add(node)

                    tokens.rightParenthesis -> close(node, tokens.leftParenthesis)

                    tokens.rightBracket -> close(node, tokens.leftBracket)

                    tokens.blockComment ->
                        fold(node, node.startOffset, node.startOffset + node.textLength, "<#...#>")

                    tokens.directive -> if (node.text == ".if") {
                        conditions.add(node)
                    } else if (node.text == ".end" && conditions.isNotEmpty()) {
                        // The line of the .if stays, so the condition can be read while the block is folded.
                        val start = conditions.removeAt(conditions.lastIndex)
                        val afterLine = document.getLineEndOffset(document.getLineNumber(start.startOffset))
                        fold(start, afterLine, node.startOffset + node.textLength, " ... .end")
                    }
                }
            }
            node = node.treeNext
        }
        endComments()
        return regions.toTypedArray()
    }

    override fun getPlaceholderText(node: ASTNode): String = "..."

    override fun isCollapsedByDefault(node: ASTNode): Boolean = false
}
