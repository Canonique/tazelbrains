// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.run

import co.canonique.tazelbrains.model.TazelModuleRoot
import com.intellij.execution.filters.Filter
import com.intellij.execution.filters.OpenFileHyperlinkInfo
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import java.nio.file.Path

/** Makes `file:line:column` in Tazel's and the compilers' output lead there; relative paths are in the module. */
class TazelConsoleFilter(private val project: Project, private val moduleRoot: () -> Path?) :
    Filter,
    DumbAware {
    override fun applyFilter(line: String, entireLength: Int): Filter.Result? {
        if (line.length > MAX_LINE_CHARS) return null
        val root = moduleRoot() ?: return null
        for (match in place.findAll(line)) {
            val (path, lineNumber, column) = match.destructured
            val file = TazelModuleRoot.fileAt(root, path) ?: continue
            val virtualFile = LocalFileSystem.getInstance().findFileByNioFile(file) ?: continue
            val info = OpenFileHyperlinkInfo(
                project,
                virtualFile,
                (lineNumber.toIntOrNull() ?: continue) - 1,
                ((column.toIntOrNull() ?: 1) - 1).coerceAtLeast(0),
            )
            val start = entireLength - line.length + match.range.first
            return Filter.Result(start, start + match.value.length, info)
        }
        return null
    }

    private companion object {
        const val MAX_LINE_CHARS = 4096
        val place = Regex("""((?:[A-Za-z]:)?[^\s:()'"\[\]]+\.[A-Za-z0-9+]+):(\d+)(?::(\d+))?""")
    }
}
