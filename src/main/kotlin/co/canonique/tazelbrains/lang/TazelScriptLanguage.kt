// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.lang

import com.intellij.extapi.psi.PsiFileBase
import com.intellij.lang.Language
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.fileTypes.LanguageFileType
import com.intellij.psi.FileViewProvider
import co.canonique.tazelbrains.TazelIcons
import javax.swing.Icon

/**
 * The language of Tazel's project files, `MODULE.csx` and `BUILD.csx`: C# scripts (Next.md §9). The plugin's own
 * lexer gives highlighting, brace matching and the run gutter; completion, errors and navigation come from the C#
 * language server through LSP4IJ, which this language is mapped to with the language id `csharp`.
 */
object TazelScriptLanguage : Language("TazelScript") {
    private fun readResolve(): Any = TazelScriptLanguage

    override fun getDisplayName(): String = "Tazel project file (C# script)"

    override fun isCaseSensitive(): Boolean = true
}

/**
 * The file type of `MODULE.csx` and `BUILD.csx`, bound by exact file name in plugin.xml, not by the `.csx`
 * extension, so other C# scripts keep whatever support the IDE gives them.
 */
object TazelScriptFileType : LanguageFileType(TazelScriptLanguage) {
    private fun readResolve(): Any = TazelScriptFileType

    override fun getName(): String = "Tazel Project File"

    override fun getDescription(): String = "Tazel project file (MODULE.csx, BUILD.csx)"

    override fun getDefaultExtension(): String = "csx"

    override fun getIcon(): Icon = TazelIcons.ProjectFile

    /** The names that make a file a Tazel project file. */
    val fileNames: Set<String> = setOf("MODULE.csx", "BUILD.csx")
}

/** A parsed project file. Its tree is flat: the file holds the tokens of [TazelScriptLexer] in order. */
class TazelScriptFile(viewProvider: FileViewProvider) : PsiFileBase(viewProvider, TazelScriptLanguage) {
    override fun getFileType(): FileType = TazelScriptFileType

    override fun toString(): String = "Tazel project file"

    /** Whether this is the module's `MODULE.csx`. */
    val isModuleFile: Boolean get() = name == "MODULE.csx"
}
