// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.cli

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TazelInvocationTest {
    @Test
    fun buildsTheArgumentList() {
        val invocation = TazelInvocation.forCommand(
            TazelCommand.BUILD,
            listOf("//:a", "//b/..."),
            "release",
            "//platforms:board",
            listOf("--jobs=2"),
        )
        assertEquals(
            listOf(
                "--message-format=jsonl",
                "build",
                "//:a",
                "//b/...",
                "--mode=release",
                "--platform=//platforms:board",
                "--jobs=2",
            ),
            invocation.toArguments(),
        )
    }

    @Test
    fun runsAProgramQuietAndInPlainText() {
        val invocation = TazelInvocation.runProgram("//:a", null, null, emptyList(), listOf("-v", "--", "x y"))
        assertEquals(
            listOf("--message-format=script-friendly-stdio", "--quiet", "run", "//:a", "--", "-v", "--", "x y"),
            invocation.toArguments(),
        )
    }

    @Test
    fun knowsTheFixedCommands() {
        assertEquals(
            listOf("--message-format=jsonl", "query", "--output", "streamed-jsonproto", "//..."),
            TazelInvocation.query().toArguments(),
        )
        assertEquals(
            listOf("--message-format=jsonl", "ide", "compdb", "--output", "/x y/c.json"),
            TazelInvocation.compdb("/x y/c.json").toArguments(),
        )
        assertEquals(listOf("--message-format=jsonl", "version", "-o", "json"), TazelInvocation.version().toArguments())
    }

    @Test
    fun refusesWhatWouldBeReadAsSomethingElse() {
        fun refused(block: () -> Unit) = assertThrows(IllegalArgumentException::class.java) { block() }
        refused { TazelInvocation(emptyList()) }
        refused { TazelInvocation(listOf("build"), targets = listOf("--nocache")) }
        refused { TazelInvocation(listOf("build"), mode = "fast") }
        refused { TazelInvocation(listOf("build"), platform = "-x") }
        refused { TazelInvocation(listOf("build"), platform = "a b") }
        refused { TazelInvocation(listOf("build"), extraArguments = listOf("--")) }
        refused { TazelInvocation(listOf("build"), extraArguments = listOf("--message-format=json")) }
    }

    @Test
    fun knowsTheForbiddenExtraArguments() {
        listOf("--", "--message-format", "--message-format=x", "--message-format:x").forEach {
            assertTrue(it, TazelInvocation.isForbiddenExtraArgument(it))
        }
        assertFalse(TazelInvocation.isForbiddenExtraArgument("--jobs=1"))
    }

    @Test
    fun namesTheCommands() {
        assertEquals(TazelCommand.TEST, TazelCommand.of("test"))
        assertEquals(TazelCommand.BUILD, TazelCommand.of("odd"))
        assertEquals(TazelCommand.BUILD, TazelCommand.of(null))
        assertEquals(listOf(TazelCommand.TEST, TazelCommand.COVERAGE), TazelCommand.entries.filter { it.runsTests })
    }
}
