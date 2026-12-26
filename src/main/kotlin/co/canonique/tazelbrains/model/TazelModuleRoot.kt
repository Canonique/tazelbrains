// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.model

import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import co.canonique.tazelbrains.protocol.Label
import co.canonique.tazelbrains.settings.CompilationDatabaseLocation
import co.canonique.tazelbrains.settings.TazelProjectSettings
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/** Finds the Tazel module of a project and the places derived from it. */
object TazelModuleRoot {
    /** The name of the module file that marks a module root. */
    const val MODULE_FILE = "MODULE.csx"

    /**
     * The module root: the project directory, or the directory the project settings name relative to it, when it
     * holds `MODULE.csx`; null otherwise. A configured path may not leave the project directory.
     */
    fun find(project: Project): Path? {
        val base = project.guessProjectDir()?.toNioPathOrNull() ?: project.basePath?.let(::pathOrNull) ?: return null
        val configured = TazelProjectSettings.getInstance(project).state.moduleRoot.orEmpty()
        return resolve(base, configured)
    }

    /** The module root for [projectDirectory] and the configured relative path; see [find]. */
    fun resolve(projectDirectory: Path, configured: String): Path? {
        val base = projectDirectory.toAbsolutePath().normalize()
        val root = if (configured.isBlank()) base else pathOrNull(configured.trim())?.let { base.resolve(it).normalize() } ?: return null
        if (!root.startsWith(base)) return null
        return root.takeIf { Files.isRegularFile(it.resolve(MODULE_FILE)) }
    }

    /** Where sync writes `compile_commands.json` for [location]. */
    fun compilationDatabase(moduleRoot: Path, location: CompilationDatabaseLocation): Path = when (location) {
        CompilationDatabaseLocation.TAZEL_DIRECTORY -> moduleRoot.resolve(".tazel").resolve("ide").resolve("compile_commands.json")
        CompilationDatabaseLocation.MODULE_ROOT -> moduleRoot.resolve("compile_commands.json")
    }

    /**
     * The package of a `BUILD.csx` at [buildFile] under [moduleRoot] (`""` for the root package), or null when the
     * file is outside the module or is not a `BUILD.csx`.
     */
    fun packageOf(moduleRoot: Path, buildFile: Path): String? {
        if (buildFile.fileName?.toString() != "BUILD.csx") return null
        val directory = buildFile.toAbsolutePath().normalize().parent ?: return null
        val root = moduleRoot.toAbsolutePath().normalize()
        if (!directory.startsWith(root)) return null
        return Label.packageOf(root.relativize(directory).joinToString("/"))
    }

    /** [file] relative to [moduleRoot] with `/` separators, or null when it is outside. */
    fun relativePath(moduleRoot: Path, file: Path): String? {
        val root = moduleRoot.toAbsolutePath().normalize()
        val normalized = file.toAbsolutePath().normalize()
        if (!normalized.startsWith(root)) return null
        return root.relativize(normalized).joinToString("/")
    }

    private fun pathOrNull(text: String): Path? = try {
        Path.of(text)
    } catch (_: InvalidPathException) {
        null
    }

    private fun com.intellij.openapi.vfs.VirtualFile.toNioPathOrNull(): Path? = try {
        toNioPath()
    } catch (_: UnsupportedOperationException) {
        null
    }
}
