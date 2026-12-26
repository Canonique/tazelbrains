// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.model

import co.canonique.tazelbrains.settings.CompilationDatabaseLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Path

class TazelModuleRootTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val root: Path get() = folder.root.toPath().toRealPath()

    private fun file(name: String) = File(root.toFile(), name).apply {
        parentFile.mkdirs()
        writeText("")
    }

    @Test
    fun findsTheNearestModule() {
        file("MODULE.csx")
        file("inner/MODULE.csx")
        file("inner/a/b/x")
        file("other/x")
        assertEquals(root.resolve("inner"), TazelModuleRoot.nearest(root.resolve("inner/a/b")))
        assertEquals(root, TazelModuleRoot.resolve(root.resolve("other"), " "))
    }

    @Test
    fun takesAConfiguredDirectoryInsideTheProject() {
        file("sub/MODULE.csx")
        assertEquals(root.resolve("sub"), TazelModuleRoot.resolve(root, " sub "))
        assertNull(TazelModuleRoot.resolve(root, "none"))
        assertNull(TazelModuleRoot.resolve(root.resolve("sub"), ".."))
        assertNull(TazelModuleRoot.resolve(root, "a\u0000b"))
        assertNull(TazelModuleRoot.resolve(root, "/etc"))
    }

    @Test
    fun placesTheCompilationDatabase() {
        assertEquals(
            root.resolve(".tazel/ide/compile_commands.json"),
            TazelModuleRoot.compilationDatabase(root, CompilationDatabaseLocation.TAZEL_DIRECTORY),
        )
        assertEquals(
            root.resolve("compile_commands.json"),
            TazelModuleRoot.compilationDatabase(root, CompilationDatabaseLocation.MODULE_ROOT),
        )
        assertNull(TazelModuleRoot.compilationDatabase(root, CompilationDatabaseLocation.NONE))
    }

    @Test
    fun namesThePackageOfABuildFile() {
        assertEquals("", TazelModuleRoot.packageOf(root, root.resolve("BUILD.csx")))
        assertEquals("a/b", TazelModuleRoot.packageOf(root, root.resolve("a/b/BUILD.csx")))
        assertNull(TazelModuleRoot.packageOf(root, root.resolve("MODULE.csx")))
        assertNull(TazelModuleRoot.packageOf(root.resolve("a"), root.resolve("BUILD.csx")))
    }

    @Test
    fun resolvesPrintedPathsButNoNetworkPath() {
        assertEquals(root.resolve("a/b.c"), TazelModuleRoot.fileAt(root, "a/./b.c"))
        assertEquals(Path.of("/usr/include/x.h"), TazelModuleRoot.fileAt(root, "/usr/include/x.h"))
        assertNull(TazelModuleRoot.fileAt(root, "//server/share/x.c"))
        assertNull(TazelModuleRoot.fileAt(root, "\\\\server\\share\\x.c"))
        assertNull(TazelModuleRoot.fileAt(root, "a\u0000"))
    }
}
