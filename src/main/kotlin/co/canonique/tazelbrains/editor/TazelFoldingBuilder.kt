// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.editor

import co.canonique.tazelbrains.lang.TazelTokenTypes
import com.intellij.lang.ASTNode
import com.intellij.lang.folding.FoldingBuilderEx
import com.intellij.lang.folding.FoldingDescriptor
import com.intellij.openapi.editor.Document
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement

/** Folds brackets that span lines, block comments and runs of line comments. */
class TazelFoldingBuilder :
    FoldingBuilderEx(),
    DumbAware {
    override fun buildFoldRegions(root: PsiElement, document: Document, quick: Boolean): Array<FoldingDescriptor> {
        val regions = ArrayList<FoldingDescriptor>()
        val open = ArrayList<ASTNode>()
        var comments: ASTNode? = null
        var lastComment: ASTNode? = null

        fun fold(node: ASTNode, end: Int, placeholder: String) {
            val range = TextRange(node.startOffset, end)
            if (document.getLineNumber(range.startOffset) < document.getLineNumber(range.endOffset)) {
                regions.add(FoldingDescriptor(node, range, null, placeholder))
            }
        }

        fun endComments() {
            val first = comments
            val last = lastComment
            if (first != null && last != null) fold(first, last.startOffset + last.textLength, "//...")
            comments = null
            lastComment = null
        }

        var node = root.node.firstChildNode
        while (node != null) {
            val type = node.elementType
            when {
                type == TazelTokenTypes.LINE_COMMENT -> {
                    if (comments == null) comments = node
                    lastComment = node
                }

                // A blank line ends a run of comments.
                type == TazelTokenTypes.WHITE_SPACE -> if (node.chars.count { it == '\n' } > 1) endComments()

                else -> {
                    endComments()
                    when (type) {
                        in OPENING -> open.add(node)

                        in CLOSING -> {
                            val index = open.indexOfLast { it.elementType == CLOSING[type] }
                            if (index >= 0) {
                                val start = open[index]
                                fold(start, node.startOffset + node.textLength, start.text + "..." + node.text)
                                while (open.size > index) open.removeAt(open.lastIndex)
                            }
                        }

                        TazelTokenTypes.BLOCK_COMMENT -> fold(node, node.startOffset + node.textLength, "/*...*/")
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

    private companion object {
        val OPENING = setOf(TazelTokenTypes.LBRACE, TazelTokenTypes.LPAREN, TazelTokenTypes.LBRACKET)
        val CLOSING = mapOf(
            TazelTokenTypes.RBRACE to TazelTokenTypes.LBRACE,
            TazelTokenTypes.RPAREN to TazelTokenTypes.LPAREN,
            TazelTokenTypes.RBRACKET to TazelTokenTypes.LBRACKET,
        )
    }
}
