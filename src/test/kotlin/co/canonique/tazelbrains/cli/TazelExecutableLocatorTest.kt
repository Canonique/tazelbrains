// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.cli

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Path

class TazelExecutableLocatorTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun file(name: String, executable: Boolean = true): Path {
        val file = File(folder.root, name)
        file.parentFile.mkdirs()
        file.writeText("#!/bin/sh\n")
        file.setExecutable(executable)
        return file.toPath()
    }

    private fun locator(path: String, windows: Boolean = false) =
        TazelExecutableLocator(mapOf("PATH" to path), windows, folder.root.path)

    private fun found(result: TazelExecutableLocator.Result) = (result as TazelExecutableLocator.Result.Found).path

    private fun reason(result: TazelExecutableLocator.Result) =
        (result as TazelExecutableLocator.Result.BadConfiguredPath).reason

    @Test
    fun searchesPathThenTheUsualPlaces() {
        val onPath = file("bin/tazel")
        val elsewhere = file("opt/tazel")
        val path = listOf("", "relative", "\u0000", onPath.parent.toString()).joinToString(File.pathSeparator)
        assertEquals(onPath, found(locator(path).locate("tazel", null, listOf("~/opt/tazel"))))
        assertEquals(elsewhere, found(locator("").locate("tazel", " ", listOf("relative/tazel", "~/opt/tazel"))))
    }

    @Test
    fun saysWhereItSearched() {
        file("bin/tazel", executable = false)
        val result = locator("${folder.root}/bin").locate("tazel", null)
        assertEquals(listOf("${folder.root}/bin/tazel"), (result as TazelExecutableLocator.Result.NotFound).searched)
        val none = TazelExecutableLocator(emptyMap(), false, null).locate("tazel", null)
        assertTrue((none as TazelExecutableLocator.Result.NotFound).searched.isEmpty())
    }

    @Test
    fun takesTheConfiguredPathOrNothing() {
        val good = file("my/tazel")
        file("bin/tazel")
        val locator = locator("${folder.root}/bin")
        assertEquals(good, found(locator.locate("tazel", " $good ")))
        assertEquals(good, found(locator.locate("tazel", "~/my/tazel")))
        assertEquals(TazelExecutableLocator.Reason.MISSING, reason(locator.locate("tazel", "${folder.root}/no")))
        assertEquals(TazelExecutableLocator.Reason.NOT_ABSOLUTE, reason(locator.locate("tazel", "my/tazel")))
        assertEquals(TazelExecutableLocator.Reason.INVALID, reason(locator.locate("tazel", "/a\u0000b")))
        val plain = file("my/plain", executable = false)
        assertEquals(TazelExecutableLocator.Reason.NOT_EXECUTABLE, reason(locator.locate("tazel", "$plain")))
    }

    @Test
    fun takesOnlyProgramsOnWindows() {
        val batch = file("w/tazel.cmd")
        val program = file("w/tazel.exe")
        val locator = locator("${folder.root}/w", windows = true)
        assertEquals(program, found(locator.locate("tazel", null)))
        assertEquals(TazelExecutableLocator.Reason.NOT_A_PROGRAM, reason(locator.locate("tazel", "$batch")))
        assertEquals(program, found(locator.locate("tazel", "$program")))
        assertTrue(TazelExecutableLocator.defaultTazelPlaces(true).all { it.endsWith(".exe") })
        assertTrue(TazelExecutableLocator.defaultTazelPlaces(false).none { it.endsWith(".exe") })
    }
}
