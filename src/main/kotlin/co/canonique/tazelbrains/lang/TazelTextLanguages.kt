// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.lang

import co.canonique.tazelbrains.TazelIcons
import com.intellij.extapi.psi.ASTWrapperPsiElement
import com.intellij.extapi.psi.PsiFileBase
import com.intellij.lang.ASTNode
import com.intellij.lang.Language
import com.intellij.lang.ParserDefinition
import com.intellij.lang.PsiBuilder
import com.intellij.lang.PsiParser
import com.intellij.lexer.Lexer
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.fileTypes.LanguageFileType
import com.intellij.openapi.project.Project
import com.intellij.psi.FileViewProvider
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType
import com.intellij.psi.tree.IFileElementType
import com.intellij.psi.tree.TokenSet
import javax.swing.Icon

// Tazel has three syntaxes for its text files; each is a language of its own here.

/** `tazel_options.txt`, `tazel_custom.txt`, `tazel_envs.txt` and the two files of the Ferme. */
object TazelConfigLanguage : Language("TazelConfig") {
    private fun readResolve(): Any = TazelConfigLanguage

    override fun getDisplayName(): String = "Tazel configuration"
}

/** `tazel_registries.txt`. */
object TazelRegistriesLanguage : Language("TazelRegistries") {
    private fun readResolve(): Any = TazelRegistriesLanguage

    override fun getDisplayName(): String = "Tazel registries"
}

/** `.tazelignore`. */
object TazelIgnoreLanguage : Language("TazelIgnore") {
    private fun readResolve(): Any = TazelIgnoreLanguage

    override fun getDisplayName(): String = "Tazel ignore rules"
}

/** A token of one of the text files. */
class TazelTextTokenType(debugName: String, language: Language) : IElementType(debugName, language) {
    override fun toString(): String = "TazelTextTokenType." + super.toString()
}

/** The tokens of one syntax; a syntax does not use every one of them. */
class TazelTextTokens(language: Language) {
    val file = IFileElementType(language)
    val lineComment = TazelTextTokenType("LINE_COMMENT", language)
    val blockComment = TazelTextTokenType("BLOCK_COMMENT", language)
    val string = TazelTextTokenType("STRING", language)

    /** `<1>` or `<*>`. */
    val placeholder = TazelTextTokenType("PLACEHOLDER", language)

    /** `.include`, `.if` and the other directives, without the rest of their line. */
    val directive = TazelTextTokenType("DIRECTIVE", language)

    /** A name before `:`, or of a registry. */
    val key = TazelTextTokenType("KEY", language)
    val name = TazelTextTokenType("NAME", language)
    val keyword = TazelTextTokenType("KEYWORD", language)
    val number = TazelTextTokenType("NUMBER", language)
    val colon = TazelTextTokenType("COLON", language)
    val semicolon = TazelTextTokenType("SEMICOLON", language)
    val dot = TazelTextTokenType("DOT", language)
    val operator = TazelTextTokenType("OPERATOR", language)
    val leftParenthesis = TazelTextTokenType("LPAREN", language)
    val rightParenthesis = TazelTextTokenType("RPAREN", language)
    val leftBracket = TazelTextTokenType("LBRACKET", language)
    val rightBracket = TazelTextTokenType("RBRACKET", language)

    /** `*`, `**`, `?` and `[...]` of an ignore pattern. */
    val wildcard = TazelTextTokenType("WILDCARD", language)

    /** A backslash and the character it makes literal in an ignore pattern. */
    val escape = TazelTextTokenType("ESCAPE", language)

    /** The expression of a `regex:` rule. */
    val regex = TazelTextTokenType("REGEX", language)

    companion object {
        val CONFIG = TazelTextTokens(TazelConfigLanguage)
        val REGISTRIES = TazelTextTokens(TazelRegistriesLanguage)
        val IGNORE = TazelTextTokens(TazelIgnoreLanguage)
    }
}

/** A file type of Tazel's text files, bound by exact name in plugin.xml: other `.txt` files stay plain text. */
abstract class TazelTextFileType(
    language: Language,
    private val typeName: String,
    private val text: String,
    private val extension: String,
    /** The names that make a file one of this type. */
    val fileNames: Set<String>,
    val tokens: TazelTextTokens,
) : LanguageFileType(language) {
    override fun getName(): String = typeName

    override fun getDescription(): String = text

    override fun getDefaultExtension(): String = extension

    override fun getIcon(): Icon = TazelIcons.ProjectFile
}

/** See [TazelConfigLanguage]. */
object TazelConfigFileType : TazelTextFileType(
    TazelConfigLanguage,
    "Tazel Configuration File",
    "Tazel configuration file (tazel_options.txt and its like)",
    "txt",
    setOf("tazel_options.txt", "tazel_custom.txt", "tazel_envs.txt", "ferme_options.txt", "ferme_worker_options.txt"),
    TazelTextTokens.CONFIG,
) {
    private fun readResolve(): Any = TazelConfigFileType
}

/** See [TazelRegistriesLanguage]. */
object TazelRegistriesFileType : TazelTextFileType(
    TazelRegistriesLanguage,
    "Tazel Registries File",
    "Tazel registries file (tazel_registries.txt)",
    "txt",
    setOf("tazel_registries.txt"),
    TazelTextTokens.REGISTRIES,
) {
    private fun readResolve(): Any = TazelRegistriesFileType
}

/** See [TazelIgnoreLanguage]. */
object TazelIgnoreFileType : TazelTextFileType(
    TazelIgnoreLanguage,
    "Tazel Ignore File",
    "Tazel ignore file (.tazelignore)",
    "tazelignore",
    setOf(".tazelignore"),
    TazelTextTokens.IGNORE,
) {
    private fun readResolve(): Any = TazelIgnoreFileType
}

/** A parsed text file: like a project file, its tree is flat and holds the tokens in order. */
class TazelTextPsiFile(viewProvider: FileViewProvider, val type: TazelTextFileType) :
    PsiFileBase(viewProvider, type.language) {
    override fun getFileType(): FileType = type

    override fun toString(): String = type.name
}

/** The flat tree of one syntax, for highlighting, folding and commenting. */
abstract class TazelTextParserDefinition(private val type: TazelTextFileType, private val lexer: () -> Lexer) :
    ParserDefinition {
    private val comments = TokenSet.create(type.tokens.lineComment, type.tokens.blockComment)
    private val strings = TokenSet.create(type.tokens.string)

    override fun createLexer(project: Project?): Lexer = lexer()

    override fun createParser(project: Project?): PsiParser = PsiParser { root: IElementType, builder: PsiBuilder ->
        val marker = builder.mark()
        while (!builder.eof()) builder.advanceLexer()
        marker.done(root)
        builder.treeBuilt
    }

    override fun getFileNodeType(): IFileElementType = type.tokens.file

    override fun getCommentTokens(): TokenSet = comments

    override fun getStringLiteralElements(): TokenSet = strings

    override fun getWhitespaceTokens(): TokenSet = TokenSet.create(TokenType.WHITE_SPACE)

    override fun createElement(node: ASTNode): PsiElement = ASTWrapperPsiElement(node)

    override fun createFile(viewProvider: FileViewProvider): PsiFile = TazelTextPsiFile(viewProvider, type)
}

class TazelConfigParserDefinition : TazelTextParserDefinition(TazelConfigFileType, ::TazelConfigLexer)

class TazelRegistriesParserDefinition : TazelTextParserDefinition(TazelRegistriesFileType, ::TazelRegistriesLexer)

class TazelIgnoreParserDefinition : TazelTextParserDefinition(TazelIgnoreFileType, ::TazelIgnoreLexer)
