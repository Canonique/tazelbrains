// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.model

import co.canonique.tazelbrains.protocol.Label
import co.canonique.tazelbrains.settings.CompilationDatabaseLocation
import co.canonique.tazelbrains.settings.TazelProjectSettings
import com.intellij.openapi.project.Project
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/** Finds the Tazel module of a project and the places derived from it. These read the file system. */
object TazelModuleRoot {
    /** The name of the module file that marks a module root. */
    const val MODULE_FILE = "MODULE.csx"

    /** The name of the file that declares a package's targets. */
    const val BUILD_FILE = "BUILD.csx"

    /** The names of the project files. */
    val PROJECT_FILES: Set<String> = setOf(MODULE_FILE, BUILD_FILE)

    /**
     * The module root of [project]: the directory the project settings name, else the project directory or its
     * nearest parent that holds `MODULE.csx`; null when there is none. A root above the project directory is not
     * covered by the project being trusted: see [co.canonique.tazelbrains.TazelTrust].
     */
    fun find(project: Project): Path? {
        val base = project.basePath?.let(::pathOrNull) ?: return null
        val configured = TazelProjectSettings.getInstance(project).state.moduleDirectory.orEmpty()
        return resolve(base, configured)
    }

    /**
     * The module root for [projectDirectory] and the configured relative path; see [find]. A configured path may not
     * leave the project directory.
     */
    fun resolve(projectDirectory: Path, configured: String): Path? {
        val base = projectDirectory.toAbsolutePath().normalize()
        if (configured.isBlank()) return nearest(base)
        val root = pathOrNull(configured.trim())?.let { base.resolve(it).normalize() } ?: return null
        if (!root.startsWith(base)) return null
        return root.takeIf { Files.isRegularFile(it.resolve(MODULE_FILE)) }
    }

    /** [directory] or its nearest parent that holds `MODULE.csx`, as `tazel` itself looks for it. */
    fun nearest(directory: Path): Path? = generateSequence(directory.toAbsolutePath().normalize()) { it.parent }
        .firstOrNull { Files.isRegularFile(it.resolve(MODULE_FILE)) }

    /** Where sync writes `compile_commands.json` for [location], or null for nowhere. */
    fun compilationDatabase(moduleRoot: Path, location: CompilationDatabaseLocation): Path? = when (location) {
        CompilationDatabaseLocation.TAZEL_DIRECTORY ->
            moduleRoot.resolve(".tazel").resolve("ide").resolve("compile_commands.json")

        CompilationDatabaseLocation.MODULE_ROOT -> moduleRoot.resolve("compile_commands.json")

        CompilationDatabaseLocation.NONE -> null
    }

    /**
     * The package of a `BUILD.csx` at [buildFile] under [moduleRoot] (`""` for the root package), or null when the
     * file is outside the module or is not a `BUILD.csx`.
     */
    fun packageOf(moduleRoot: Path, buildFile: Path): String? {
        if (buildFile.fileName?.toString() != BUILD_FILE) return null
        val directory = buildFile.toAbsolutePath().normalize().parent ?: return null
        val root = moduleRoot.toAbsolutePath().normalize()
        if (!directory.startsWith(root)) return null
        return Label.packageOf(root.relativize(directory).joinToString("/"))
    }

    /**
     * The file that [text], a path Tazel or a compiler printed, names: relative paths are below [moduleRoot]. Null for
     * what is no path here, and for a network path, which would make the computer talk to the server it names.
     */
    fun fileAt(moduleRoot: Path, text: String): Path? {
        if (text.startsWith("\\\\") || text.startsWith("//")) return null
        return pathOrNull(text)?.let { moduleRoot.resolve(it).normalize() }
    }

    private fun pathOrNull(text: String): Path? = try {
        Path.of(text)
    } catch (_: InvalidPathException) {
        null
    }
}
