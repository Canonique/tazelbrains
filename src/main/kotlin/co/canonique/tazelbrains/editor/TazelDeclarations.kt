// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.editor

import co.canonique.tazelbrains.lang.TargetDeclaration
import co.canonique.tazelbrains.lang.TargetDeclarations
import co.canonique.tazelbrains.lang.TazelScriptFile
import co.canonique.tazelbrains.model.TazelModuleRoot
import co.canonique.tazelbrains.protocol.Label
import co.canonique.tazelbrains.protocol.TazelTarget
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import java.nio.file.Path

/** The target declarations of `BUILD.csx` files in the IDE's tree. Call in a read action. */
object TazelDeclarations {
    private val DECLARATIONS = Key.create<CachedValue<List<TargetDeclaration>>>("tazel.declarations")

    /** A declaration with its label and the root of the module it is in. */
    data class Declared(val declaration: TargetDeclaration, val label: Label, val moduleRoot: VirtualFile)

    /** The declarations of [file], kept until it changes. */
    fun of(file: TazelScriptFile): List<TargetDeclaration> {
        if (file.name != TazelModuleRoot.BUILD_FILE) return emptyList()
        return CachedValuesManager.getCachedValue(file, DECLARATIONS) {
            CachedValueProvider.Result.create(TargetDeclarations.find(file.viewProvider.contents), file)
        }
    }

    /** The declaration whose name is the string literal [element] (a leaf of the file), or null. */
    fun at(element: PsiElement): Declared? {
        if (element.firstChild != null) return null
        val file = element.containingFile as? TazelScriptFile ?: return null
        val declaration = of(file).firstOrNull { it.nameStart == element.textRange.startOffset } ?: return null
        val virtualFile = file.originalFile.virtualFile ?: return null
        val moduleRoot = moduleRootOf(virtualFile) ?: return null
        val packagePath = VfsUtilCore.getRelativePath(virtualFile.parent, moduleRoot)?.let(Label::packageOf)
            ?: return null
        return Declared(declaration, Label(null, packagePath, declaration.name), moduleRoot)
    }

    /** The nearest directory above [file] that holds `MODULE.csx`. */
    fun moduleRootOf(file: VirtualFile): VirtualFile? = generateSequence(file.parent) { it.parent }
        .firstOrNull { it.findChild(TazelModuleRoot.MODULE_FILE) != null }

    /**
     * The element that declares [target] of the module at [moduleRoot]: the name's literal when the declaration is
     * found in the text, else what is on the line Tazel named (a name built in code, or a helper's call).
     */
    fun find(project: Project, moduleRoot: Path, target: TazelTarget): PsiElement? {
        val location = target.location ?: return null
        val path = TazelModuleRoot.fileAt(moduleRoot, location.file) ?: return null
        if (!path.startsWith(moduleRoot)) return null
        val virtualFile = LocalFileSystem.getInstance().findFileByNioFile(path) ?: return null
        val file = PsiManager.getInstance(project).findFile(virtualFile) ?: return null
        val declared = (file as? TazelScriptFile)?.let(::of)?.firstOrNull { it.name == target.label.name }
        if (declared != null) return file.findElementAt(declared.nameStart) ?: file
        val document = file.viewProvider.document ?: return file
        val line = (location.line - 1).coerceIn(0, (document.lineCount - 1).coerceAtLeast(0))
        val start = document.getLineStartOffset(line)
        val indent = document.charsSequence.drop(start).takeWhile { it == ' ' || it == '\t' }.length
        return file.findElementAt(start + indent) ?: file
    }
}
