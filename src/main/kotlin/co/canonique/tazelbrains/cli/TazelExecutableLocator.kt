// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.cli

import java.io.File
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/**
 * Finds an executable the user installed: the plugin drives the `tazel` the user installed and never bundles one
 * (TazelBrains.md).
 *
 * Order: the configured path, when set (an unusable configured path is an error, with no fallback, as Tazel's own
 * tool lookup decides, Next.md §2.1); then `PATH`, skipping empty and relative entries so the project directory is
 * never searched by accident; then the usual install places.
 */
class ExecutableLocator(
    private val environment: Map<String, String> = System.getenv(),
    private val isWindows: Boolean = File.separatorChar == '\\',
    private val home: String? = System.getProperty("user.home"),
) {
    /** The outcome of a lookup. */
    sealed interface Result {
        data class Found(val path: Path) : Result
        data class NotFound(val searched: List<String>) : Result
        data class BadConfiguredPath(val path: String, val reason: String) : Result
    }

    /** Finds [name] (without `.exe`); [configured] is the user's setting, blank for none. */
    fun locate(name: String, configured: String?, extraPlaces: List<String> = emptyList()): Result {
        if (!configured.isNullOrBlank()) {
            val path = try {
                Path.of(expandHome(configured.trim()))
            } catch (_: InvalidPathException) {
                return Result.BadConfiguredPath(configured, "not a valid path")
            }
            return when {
                !path.isAbsolute -> Result.BadConfiguredPath(configured, "not an absolute path")
                !Files.isRegularFile(path) -> Result.BadConfiguredPath(configured, "no such file")
                !Files.isExecutable(path) -> Result.BadConfiguredPath(configured, "not executable")
                else -> Result.Found(path)
            }
        }

        val searched = ArrayList<String>()
        for (directory in pathEntries()) {
            for (candidate in candidates(name)) {
                val path = directory.resolve(candidate)
                searched += path.toString()
                if (Files.isRegularFile(path) && Files.isExecutable(path)) return Result.Found(path)
            }
        }
        for (place in extraPlaces) {
            val path = try {
                Path.of(expandHome(place))
            } catch (_: InvalidPathException) {
                continue
            }
            searched += path.toString()
            if (path.isAbsolute && Files.isRegularFile(path) && Files.isExecutable(path)) return Result.Found(path)
        }
        return Result.NotFound(searched)
    }

    private fun pathEntries(): List<Path> {
        val value = environment["PATH"] ?: environment["Path"] ?: return emptyList()
        return value.split(File.pathSeparatorChar)
            .filter { it.isNotBlank() }
            .mapNotNull { entry ->
                try {
                    Path.of(entry).takeIf { it.isAbsolute }
                } catch (_: InvalidPathException) {
                    null
                }
            }
    }

    private fun candidates(name: String): List<String> = if (isWindows) listOf("$name.exe", "$name.cmd", name) else listOf(name)

    private fun expandHome(path: String): String =
        if (home != null && (path == "~" || path.startsWith("~/"))) home + path.substring(1) else path

    companion object {
        /** Where `tazel` is usually installed when it is not on PATH. */
        fun defaultTazelPlaces(isWindows: Boolean = File.separatorChar == '\\'): List<String> =
            if (isWindows) {
                listOf("~/AppData/Local/Programs/Tazel/tazel.exe", "~/.local/bin/tazel.exe")
            } else {
                listOf("~/.local/bin/tazel", "/usr/local/bin/tazel", "/opt/homebrew/bin/tazel")
            }
    }
}
