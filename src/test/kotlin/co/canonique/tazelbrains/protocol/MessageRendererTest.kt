// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.protocol

import org.junit.Assert.assertEquals
import org.junit.Test

class MessageRendererTest {
    private fun assertRenders(expected: String, message: TazelMessage) =
        assertEquals(expected, MessageRenderer.render(message))

    @Test
    fun rendersProgress() {
        assertRenders("INFO loading\n", TazelMessage.Status("loading"))
        assertRenders("[1/2] CC a.c\n", TazelMessage.Action(1, 2, "CC a.c", null))
        assertRenders("[1/2] CC a.c\nw\n", TazelMessage.Action(1, 2, "CC a.c", "w\n\n"))
        assertRenders("SUCCESS done\n", TazelMessage.Success("done"))
    }

    @Test
    fun quotesTheCommandOfAFailedAction() {
        assertRenders(
            "FAILED CC\n  cc 'a b' 'it'\\''s' ''\nboom\n",
            TazelMessage.ActionFailed("CC", listOf("cc", "a b", "it's", ""), "boom"),
        )
        assertRenders("FAILED CC\n", TazelMessage.ActionFailed("CC", emptyList(), ""))
    }

    @Test
    fun rendersErrorsAndDiagnostics() {
        assertRenders("error: m\n", TazelMessage.Error(null, "m", null))
        assertRenders(
            "error[E1]: m\n  help: h\n  more: tazel explain E1\n",
            TazelMessage.Error("E1", "m", "h"),
        )
        assertRenders(
            "f:1:2: error[E1]: m\n  help: h\n",
            TazelMessage.Diagnostic("E1", "m", "f", 1, 2, null, null, "h"),
        )
        assertRenders("error: m\n", TazelMessage.Diagnostic(null, "m", null, null, null, null, null, null))
        assertRenders("f: error: m\n", TazelMessage.Diagnostic(null, "m", "f", null, null, null, null, null))
        assertRenders("warning: w\n", TazelMessage.Warning("w"))
    }

    @Test
    fun rendersTestsAndData() {
        assertRenders("PASSED //:t (0.500 s)\n", TazelMessage.Test("//:t", TestStatus.PASSED, 0.5))
        assertRenders("NOT-BUILT //:t\n", TazelMessage.Test("//:t", TestStatus.NOT_BUILT, null))
        assertRenders("TESTS 1 passed, 2 failed, 3 total\n", TazelMessage.TestSummary(1, 2, 3))
        assertRenders("LOG //:t\nline\n", TazelMessage.TestLog("//:t", "line\n"))
        assertRenders("o\n", TazelMessage.Output("o\n"))
        assertRenders("a\tb\n1\t2\n", TazelMessage.Table(listOf("a", "b"), listOf(listOf("1", "2"))))
        assertRenders("{}\n", TazelMessage.Unknown("x", "{}"))
        assertRenders("t\n", TazelMessage.Text("t"))
    }
}
