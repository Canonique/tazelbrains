// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.cli

import java.io.File
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/**
 * Finds an executable the user installed: the plugin drives the `tazel` the user installed and never bundles one.
 *
 * Order: the configured path, when set (an unusable configured path is an error, with no fallback, as Tazel's own
 * tool lookup decides); then `PATH`, skipping empty and relative entries so the project directory is never searched by
 * accident; then the usual install places. On Windows only an `.exe` counts: a batch file would run through `cmd.exe`,
 * which reads the arguments as a shell does.
 */
class TazelExecutableLocator(
    private val environment: Map<String, String> = System.getenv(),
    private val isWindows: Boolean = File.separatorChar == '\\',
    private val home: String? = System.getProperty("user.home"),
) {
    /** Why a configured path cannot be run. */
    enum class Reason { INVALID, NOT_ABSOLUTE, MISSING, NOT_EXECUTABLE, NOT_A_PROGRAM }

    /** The outcome of a lookup. */
    sealed interface Result {
        data class Found(val path: Path) : Result
        data class NotFound(val searched: List<String>) : Result
        data class BadConfiguredPath(val path: String, val reason: Reason) : Result
    }

    /** Finds [name] (without `.exe`); [configured] is the user's setting, blank for none. */
    fun locate(name: String, configured: String?, extraPlaces: List<String> = emptyList()): Result {
        if (!configured.isNullOrBlank()) return checkConfigured(configured)

        val fileName = if (isWindows) "$name.exe" else name
        val candidates = pathEntries().map { it.resolve(fileName) } +
            extraPlaces.mapNotNull { pathOrNull(expandHome(it)) }.filter { it.isAbsolute }
        val found = candidates.firstOrNull { Files.isRegularFile(it) && Files.isExecutable(it) }
        return if (found != null) Result.Found(found) else Result.NotFound(candidates.map(Path::toString))
    }

    private fun checkConfigured(configured: String): Result {
        val path = pathOrNull(expandHome(configured.trim()))
            ?: return Result.BadConfiguredPath(configured, Reason.INVALID)
        val reason = when {
            !path.isAbsolute -> Reason.NOT_ABSOLUTE
            !Files.isRegularFile(path) -> Reason.MISSING
            !Files.isExecutable(path) -> Reason.NOT_EXECUTABLE
            isWindows && !path.toString().endsWith(".exe", ignoreCase = true) -> Reason.NOT_A_PROGRAM
            else -> return Result.Found(path)
        }
        return Result.BadConfiguredPath(configured, reason)
    }

    private fun pathEntries(): List<Path> {
        val value = environment["PATH"] ?: environment["Path"] ?: return emptyList()
        return value.split(File.pathSeparatorChar)
            .filter { it.isNotBlank() }
            .mapNotNull { pathOrNull(it)?.takeIf(Path::isAbsolute) }
    }

    private fun pathOrNull(text: String): Path? = try {
        Path.of(text)
    } catch (_: InvalidPathException) {
        null
    }

    private fun expandHome(path: String): String =
        if (home != null && (path == "~" || path.startsWith("~/"))) home + path.substring(1) else path

    companion object {
        /** Where `tazel` is usually installed when it is not on PATH. */
        fun defaultTazelPlaces(isWindows: Boolean = File.separatorChar == '\\'): List<String> = if (isWindows) {
            listOf("~/AppData/Local/Programs/Tazel/tazel.exe", "~/.local/bin/tazel.exe")
        } else {
            listOf("~/.local/bin/tazel", "/usr/local/bin/tazel", "/opt/homebrew/bin/tazel")
        }
    }
}
