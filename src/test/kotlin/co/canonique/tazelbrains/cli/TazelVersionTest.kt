// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.cli

import co.canonique.tazelbrains.protocol.TazelMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TazelVersionTest {
    @Test
    fun readsAndOrdersVersions() {
        val versions = listOf("0.8.0-rc.1", "0.8.0", "0.8.3+linux", "0.10.0", "1.0.0").map { TazelVersion.parse(it)!! }
        assertEquals(versions, versions.shuffled().sorted())
        assertEquals("0.8.0-rc.1", versions[0].toString())
        assertEquals("0.8.3", versions[2].toString())
        assertTrue(versions[0] < TazelVersion.MINIMUM)
        listOf("", "1.0", "a.b.c", "1.0.0 x", "99999999999.0.0").forEach { assertNull(it, TazelVersion.parse(it)) }
    }

    @Test
    fun readsTheVersionFromMessagesOfEitherKind() {
        val document = """{"version":"0.8.3"}"""
        val expected = TazelVersion(0, 8, 3)
        assertEquals(expected, TazelVersion.fromMessages(listOf(TazelMessage.Output(document))))
        assertEquals(expected, TazelVersion.fromMessages(listOf(TazelMessage.Text(document))))
        assertNull(TazelVersion.fromMessages(listOf(TazelMessage.Status("x"))))
    }

    @Test
    fun readsTheJsonOfTazelVersion() {
        val output = """{"version":"0.8.3","dotnet":"10.0.16","platform":"linux-amd64"}"""
        assertEquals(TazelVersion(0, 8, 3), TazelVersion.parseJson(output))
        listOf("", "[]", "{", "{}", """{"version":8}""", "[".repeat(100_000)).forEach {
            assertNull(TazelVersion.parseJson(it))
        }
    }
}
