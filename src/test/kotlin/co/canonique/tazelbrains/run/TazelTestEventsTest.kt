// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.run

import co.canonique.tazelbrains.protocol.TazelMessage
import co.canonique.tazelbrains.protocol.TestStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TazelTestEventsTest {
    private val events = TazelTestEvents()

    private fun names(lines: List<String>) = lines.map { it.removePrefix("##teamcity[").substringBefore(' ') }

    @Test
    fun reportsAFailedTestWithItsLogInASuiteForItsPackage() {
        assertEquals(emptyList<String>(), events.convert(TazelMessage.TestLog("//a:t", "it's [broken]\n")))
        val lines = events.convert(TazelMessage.Test("//a:t", TestStatus.FAILED, 1.25))
        assertEquals(
            listOf("testSuiteStarted", "testStarted", "testStdOut", "testFailed", "testFinished"),
            names(lines),
        )
        assertTrue(lines[0], "name='//a'" in lines[0] && "nodeId='suite://a'" in lines[0])
        assertTrue(lines[1], "locationHint='tazel:////a:t'" in lines[1] && "parentNodeId='suite://a'" in lines[1])
        assertTrue(lines[2], "out='it|'s |[broken|]|n'" in lines[2])
        assertTrue(lines[4], "duration='1250'" in lines[4])
    }

    @Test
    fun startsEachSuiteOnceAndClosesItAtTheEnd() {
        events.convert(TazelMessage.Test("//:a", TestStatus.PASSED, null))
        val second = events.convert(TazelMessage.Test("//:b", TestStatus.CACHED, -1.0))
        assertEquals(listOf("testStarted", "testStdOut", "testFinished"), names(second))
        assertFalse("duration" in second.last())
        assertEquals(listOf("testSuiteFinished"), names(events.finish()))
        assertEquals(emptyList<String>(), events.finish())
    }

    @Test
    fun saysWhyATestDidNotPass() {
        fun failure(status: TestStatus) =
            events.convert(TazelMessage.Test("//:${status.name}", status, null)).first { "testFailed" in it }
        assertTrue("timed out" in failure(TestStatus.TIMED_OUT))
        assertTrue("not built" in failure(TestStatus.NOT_BUILT))
        assertTrue("flaky" in events.convert(TazelMessage.Test("//:f", TestStatus.FLAKY, null)).joinToString())
    }

    @Test
    fun takesANameThatIsNoLabelAsItIs() {
        val lines = events.convert(TazelMessage.Test("odd", TestStatus.PASSED, 0.0))
        assertTrue("name='odd'" in lines[1])
        assertEquals(emptyList<String>(), events.convert(TazelMessage.Status("x")))
    }

    @Test
    fun breaksServiceMessagesInOtherOutput() {
        assertEquals("a ## teamcity[testFailed]", TazelTestEvents.defuse("a ##teamcity[testFailed]"))
    }
}
