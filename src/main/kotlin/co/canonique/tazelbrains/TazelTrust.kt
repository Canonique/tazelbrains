// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains

import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.project.Project
import java.nio.file.InvalidPathException
import java.nio.file.Path

/**
 * The one check before Tazel reads a module: project files are C# scripts, `tazel_envs.txt` can start programs, so
 * no command of Tazel runs on a module the user has not trusted.
 */
object TazelTrust {
    /** [isTrusted], or [TazelUntrustedException]. */
    fun requireTrusted(project: Project, moduleRoot: Path) {
        if (!isTrusted(project, moduleRoot)) throw TazelUntrustedException()
    }

    /** Whether [project] is trusted and, when [moduleRoot] lies outside its directory, that directory is too. */
    fun isTrusted(project: Project, moduleRoot: Path): Boolean {
        if (!TrustedProjects.isProjectTrusted(project)) return false
        val base = try {
            project.basePath?.let { Path.of(it).toAbsolutePath().normalize() }
        } catch (_: InvalidPathException) {
            null
        }
        val root = moduleRoot.toAbsolutePath().normalize()
        return (base != null && root.startsWith(base)) || TrustedProjects.isProjectTrusted(root, project)
    }
}

/** Tazel was asked to read a module the user has not trusted; nothing was run. */
class TazelUntrustedException : Exception(TazelBundle.message("tazel.untrusted"))
