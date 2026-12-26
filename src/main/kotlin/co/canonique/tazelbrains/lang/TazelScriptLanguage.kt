// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.lang

import co.canonique.tazelbrains.TazelIcons
import com.intellij.extapi.psi.PsiFileBase
import com.intellij.lang.Language
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.fileTypes.LanguageFileType
import com.intellij.psi.FileViewProvider
import javax.swing.Icon

/**
 * The language of Tazel's project files, `MODULE.csx` and `BUILD.csx`: C# scripts. The plugin's own lexer gives
 * highlighting, brace matching, folding and the run gutter; it does not know C# beyond that, so there is no
 * completion and no error checking.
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
