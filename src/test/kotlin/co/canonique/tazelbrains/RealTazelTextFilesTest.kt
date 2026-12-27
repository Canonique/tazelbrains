// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains

import co.canonique.tazelbrains.cli.TazelCli
import co.canonique.tazelbrains.cli.TazelExecutableLocator
import co.canonique.tazelbrains.editor.TazelTextCheck
import co.canonique.tazelbrains.settings.TazelApplicationSettings
import com.intellij.openapi.application.ApplicationManager
import kotlinx.coroutines.runBlocking
import java.util.concurrent.Callable

/** The check of the text files against the installed `tazel`. Not run when there is none. */
class RealTazelTextFilesTest : TazelPlatformTestCase() {
    override fun shouldRunTest(): Boolean = TazelExecutableLocator(System.getenv())
        .locate("tazel", null, TazelExecutableLocator.defaultTazelPlaces()) is TazelExecutableLocator.Result.Found

    override fun setUp() {
        super.setUp()
        TazelApplicationSettings.getInstance().state.tazelPath = ""
        // Below the project, so the user's own files are trusted with it.
        TazelCli.getInstance().extraEnvironment = mapOf("TAZEL_HOME" to moduleRoot.resolve("home").toString())
    }

    override fun tearDown() {
        try {
            TazelCli.getInstance().extraEnvironment = emptyMap()
        } catch (error: Throwable) {
            addSuppressedException(error)
        } finally {
            super.tearDown()
        }
    }

    // "line:column:width" of each problem Tazel finds in the file as written.
    private fun places(name: String, text: String): List<String> {
        val file = write(name, text).toNioPath()
        val check = ApplicationManager.getApplication().executeOnPooledThread(
            Callable { runBlocking { TazelTextCheck.problems(project, file) } },
        )
        waitFor("tazel did not end") { check.isDone }
        return check.get().map { "${it.line}:${it.column}:${it.width}" }
    }

    fun testFindsTheMistakeOfEachKindAtItsPlaceAndRunsNothing() {
        write("MODULE.csx", "")
        val marker = moduleRoot.resolve("ran")

        assertEquals(emptyList<String>(), places("tazel_options.txt", "platform: linux-amd64;\n"))
        assertEquals(listOf("2:3:8"), places("tazel_options.txt", "platform: linux-amd64;\n  nonsense: 1;\n"))
        // The broken tazel_options.txt beside them does not stand in the way of the other kinds.
        assertEquals(listOf("2:6:3"), places("tazel_envs.txt", "a: s(`touch $marker`);\n  b: abc;\n"))
        assertEquals(listOf("2:9:3"), places("tazel_custom.txt", "a: s(`touch $marker`);\nb: (\"x\" <0>);\n"))
        assertEquals(listOf("2:3:1"), places("tazel_registries.txt", "1. a\n  \"http://x\"\n"))
        assertEquals(emptyList<String>(), places("tazel_registries.txt", "1. portal-modules\n"))
        assertEquals(listOf("2:1:8"), places(".tazelignore", "# c\nregex:([\n"))
        assertEquals(emptyList<String>(), places(".tazelignore", "*.o\n"))
        assertFalse(marker.toFile().exists())
    }

    fun testLeavesAMistakeOfAnIncludedFileAlone() {
        write("included.txt", "nonsense: 1;\n")
        assertEquals(emptyList<String>(), places("tazel_options.txt", ".include \"included.txt\"\n"))
        write("tazel_options.txt", "")
        write(".tazelignore", "regex:(\n")
        write("MODULE.csx", "")
        // Tazel reads every .tazelignore of the module and stops at the first mistake, the root's here.
        assertEquals(emptyList<String>(), places("sub/.tazelignore", "*.o\n"))
    }

    fun testChecksTheUsersOwnOptionsAsTheUsers() {
        val text = "trash-max-age: 3;\nnonsense: 1;\n"
        assertEquals(listOf("2:1:8"), places("home/User/tazel_options.txt", text))
    }
}
