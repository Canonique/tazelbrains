// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class JsonlParserTest {
    private fun parse(line: String) = JsonlParser.parseLine(line)

    @Test
    fun readsEveryKind() {
        assertEquals(TazelMessage.Status("s"), parse("""{"kind":"status","text":"s"}"""))
        assertEquals(
            TazelMessage.Action(1, 2, "d", "o"),
            parse("""{"kind":"action","done":1,"total":2,"description":"d","output":"o"}"""),
        )
        assertEquals(TazelMessage.Action(0, 0, "d", null), parse("""{"kind":"action","description":"d"}"""))
        assertEquals(
            TazelMessage.ActionFailed("d", listOf("cc", "-c"), "o"),
            parse("""{"kind":"action-failed","description":"d","command":["cc","-c"],"output":"o"}"""),
        )
        assertEquals(
            TazelMessage.Error("E0500", "m", "h"),
            parse("""{"kind":"error","code":"E0500","message":"m","help":"h"}"""),
        )
        assertEquals(
            TazelMessage.Diagnostic("E0205", "m", "f", 1, 2, 3, "l", "h"),
            parse(
                """{"kind":"diagnostic","code":"E0205","message":"m","file":"f","line":1,"column":2,"width":3,""" +
                    """"label":"l","help":"h","joke":"j"}""",
            ),
        )
        assertEquals(TazelMessage.Warning("w"), parse("""{"kind":"warning","message":"w"}"""))
        assertEquals(TazelMessage.Success("ok"), parse("""{"kind":"success","message":"ok"}"""))
        assertEquals(
            TazelMessage.Test("//:t", TestStatus.TIMED_OUT, 1.5),
            parse("""{"kind":"test","label":"//:t","status":"timed-out","seconds":1.5}"""),
        )
        assertEquals(
            TazelMessage.TestSummary(1, 2, 3),
            parse("""{"kind":"test-summary","passed":1,"failed":2,"total":3}"""),
        )
        assertEquals(TazelMessage.TestSummary(0, 0, 0), parse("""{"kind":"test-summary"}"""))
        assertEquals(TazelMessage.TestLog("//:t", "x"), parse("""{"kind":"test-log","label":"//:t","log":"x"}"""))
        assertEquals(TazelMessage.TestLog("//:t", ""), parse("""{"kind":"test-log","label":"//:t"}"""))
        assertEquals(TazelMessage.Output("o"), parse("""{"kind":"output","text":"o"}"""))
        assertEquals(
            TazelMessage.Table(listOf("a"), listOf(listOf("1"))),
            parse("""{"kind":"table","columns":["a"],"rows":[[1]]}"""),
        )
        assertEquals(TazelMessage.Table(emptyList(), emptyList()), parse("""{"kind":"table","columns":null}"""))
    }

    @Test
    fun everyMessageKnowsItsKind() {
        val kinds = listOf(
            "status", "action", "action-failed", "error", "diagnostic", "warning", "success", "test", "test-summary",
            "test-log", "output", "table",
        )
        kinds.forEach { kind ->
            val line = """{"kind":"$kind","text":"t","description":"d","message":"m","label":"l"}"""
            assertEquals(kind, parse(line).kind)
        }
        assertEquals("text", parse("plain").kind)
    }

    @Test
    fun keepsWhatItDoesNotKnow() {
        listOf(
            """{"kind":"new-kind","x":1}""",
            """{"kind":"status"}""",
            """{"kind":"status","text":1}""",
            """{"kind":"action","description":"d","done":"1"}""",
            """{"kind":"action","description":"d","done":1e99}""",
            """{"kind":"action-failed","description":"d","command":"cc"}""",
            """{"kind":"action-failed","description":"d","command":[1]}""",
            """{"kind":"table","rows":{}}""",
            """{"kind":"table","rows":[1]}""",
            """{"kind":"table","rows":[[{}]]}""",
        ).forEach { assertTrue(it, parse(it) is TazelMessage.Unknown) }
    }

    @Test
    fun treatsOtherLinesAsText() {
        listOf("hello", "{not json}", "[1]", "{}", """{"kind":1}""", "{" + "[".repeat(100_000) + "}")
            .forEach { assertTrue(parse(it) is TazelMessage.Text) }
    }

    @Test
    fun refusesALineWithoutEnd() {
        assertThrows(IllegalArgumentException::class.java) { parse("x".repeat(JsonlParser.MAX_LINE_CHARS + 1)) }
    }

    @Test
    fun readsATextOfLines() {
        assertEquals(2, JsonlParser.parseAll("a\n\nb\n").size)
    }

    @Test
    fun anUnknownTestStatusIsAFailure() {
        assertEquals(TestStatus.FAILED, TestStatus.of("odd"))
        assertEquals(TestStatus.FAILED, TestStatus.of(null))
        assertEquals(
            listOf(TestStatus.PASSED, TestStatus.CACHED, TestStatus.FLAKY),
            TestStatus.entries.filter { it.isPass },
        )
    }
}
