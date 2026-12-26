// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.model

import co.canonique.tazelbrains.cli.TazelInvocation
import co.canonique.tazelbrains.cli.TazelResult
import co.canonique.tazelbrains.protocol.TazelMessage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class WorkspaceLoaderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val record = TazelMessage.Output("""{"kind":"CC.Executable","label":"//:a","location":"BUILD.csx:1"}""")
    private val clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)

    private fun result(exit: Int, vararg messages: TazelMessage, stderr: String = "") =
        TazelResult(exit, messages.toList(), stderr)

    private fun load(
        query: TazelResult,
        compdb: TazelResult = result(0),
        database: Boolean = true,
        readText: (() -> String)? = null,
    ): LoadResult = runBlocking {
        val root = folder.root.toPath()
        val file = root.resolve(".tazel/ide/compile_commands.json")
        val run: suspend (TazelInvocation) -> TazelResult = { invocation ->
            if (invocation.command.first() == "query") {
                query
            } else {
                if (compdb.succeeded) {
                    Files.writeString(file, """[{"directory":"/m","file":"a.c","arguments":["cc"]}]""")
                }
                compdb
            }
        }
        val loader = if (readText == null) {
            WorkspaceLoader(run, clock = clock)
        } else {
            WorkspaceLoader(run, { readText() }, clock)
        }
        loader.load(root, file.takeIf { database })
    }

    @Test
    fun readsTargetsAndCompileCommands() {
        val loaded = load(result(0, record)) as LoadResult.Loaded
        assertNull(loaded.warning)
        assertEquals(listOf("//:a"), loaded.workspace.targets.map { it.label.toString() })
        assertEquals("a.c", loaded.workspace.compileCommands.single().file)
        assertEquals(Instant.EPOCH, loaded.workspace.syncedAt)
    }

    @Test
    fun writesNoDatabaseWhenNotAsked() {
        val loaded = load(result(0, record), database = false) as LoadResult.Loaded
        assertNull(loaded.workspace.compilationDatabase)
        assertTrue(loaded.workspace.compileCommands.isEmpty())
    }

    @Test
    fun keepsTheTargetsWhenTheDatabaseFails() {
        val error = TazelMessage.Error("E0500", "no C compiler", null)
        val failed = load(result(0, record), result(1, error)) as LoadResult.Loaded
        assertEquals("tazel ide compdb: error[E0500]: no C compiler", failed.warning?.message)
        assertNull(failed.workspace.compilationDatabase)

        val unreadable = load(result(0, record), readText = { throw IOException("gone") }) as LoadResult.Loaded
        assertEquals("tazel ide compdb: gone", unreadable.warning?.message)
        val broken = load(result(0, record), readText = { "{" }) as LoadResult.Loaded
        assertTrue(broken.warning!!.message.startsWith("tazel ide compdb: "))
    }

    @Test
    fun saysWhyTheQueryFailed() {
        val error = TazelMessage.Error(null, "BUILD.csx:2: broken", null)
        val named = load(result(1, error)) as LoadResult.Failed
        assertEquals("tazel query: BUILD.csx:2: broken", named.failure.message)
        assertEquals(2, named.failure.problems.single().line)

        val printed = load(result(1, stderr = "crash\ntrace")) as LoadResult.Failed
        assertEquals("tazel query: crash", printed.failure.message)
        val silent = load(result(7)) as LoadResult.Failed
        assertEquals("tazel query: tazel ended with exit code 7", silent.failure.message)
    }
}
