// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QueryTargetsTest {
    private val record =
        """{"kind":"CC.Test","label":"//:t","location":"BUILD.csx:13","dependencies":["//:util",1]}"""

    @Test
    fun readsRecordsPlainOrInOutputMessages() {
        val wrapped = """{"kind":"output","text":"{\"kind\":\"CC.Executable\",\"label\":\"//a:x\"}"}"""
        val skipped = ArrayList<String>()
        val targets = QueryTargets.parse(sequenceOf(record, "", wrapped, "noise", """{"kind":"status","text":"x"}""")) {
            skipped += it
        }
        assertEquals(listOf("//:t", "//a:x"), targets.map { it.label.toString() })
        assertEquals(2, skipped.size)
        assertEquals(SourceLocation("BUILD.csx", 13), targets[0].location)
        assertEquals(listOf("//:util"), targets[0].dependencies)
        assertEquals("CC", targets[0].family)
        assertEquals(true, targets[0].isTest)
        assertEquals(false, targets[0].isExecutable)
        assertEquals(true, targets[1].isExecutable)
    }

    @Test
    fun refusesWhatIsNotARecord() {
        listOf(
            "[]",
            "{",
            """{"label":"//:t"}""",
            """{"kind":"CC.Test"}""",
            """{"kind":1,"label":"//:t"}""",
            "[".repeat(100_000),
            "x".repeat(JsonlParser.MAX_LINE_CHARS + 1),
        ).forEach { assertNull(QueryTargets.parseRecord(it)) }
    }

    @Test
    fun readsLocations() {
        assertEquals(SourceLocation("lib/BUILD.csx", 3), SourceLocation.parse("lib/BUILD.csx:3"))
        listOf(null, "BUILD.csx", "BUILD.csx:0", "BUILD.csx:99999999999").forEach {
            assertNull(SourceLocation.parse(it))
        }
    }
}
