// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ScriptOptionsTest {
    private val document = """{"schemaVersion":1,"file":"BUILD.csx","kind":"build","languageVersion":"14",""" +
        """"references":["a.dll",2],"imports":["X"],"globalsType":{"assemblyPath":"a.dll","typeName":"G"},""" +
        """"fingerprint":"f"}"""

    @Test
    fun readsADocumentAndWritesTheNotification() {
        val options = ScriptOptions.parse(document)
        assertEquals(listOf("a.dll"), options.references)
        assertEquals(GlobalsType("a.dll", "G"), options.globalsType)
        val params = options.toNotificationParams("file:///BUILD.csx")
        assertEquals("file:///BUILD.csx", params.getAsJsonObject("textDocument").get("uri").asString)
        assertEquals("14", params.getAsJsonObject("options").get("languageVersion").asString)
    }

    @Test
    fun leavesOutWhatIsAbsent() {
        val options = ScriptOptions.parse("""{"schemaVersion":1,"file":"f","globalsType":{"typeName":"G"}}""")
        assertNull(options.globalsType)
        assertEquals(emptyList<String>(), options.imports)
        assertEquals(false, options.toNotificationParams("u").getAsJsonObject("options").has("globalsType"))
    }

    @Test
    fun readsADocumentFromAMessageStream() {
        val escaped = document.replace("\"", "\\\"")
        assertEquals("BUILD.csx", ScriptOptions.parse("""{"kind":"output","text":"$escaped"}""").file)
    }

    @Test
    fun refusesOtherDocuments() {
        listOf(
            "[]",
            "{",
            "[".repeat(100_000),
            """{"schemaVersion":2,"file":"f"}""",
            """{"schemaVersion":1}""",
            """{"kind":"error","code":"E1","message":"m"}""",
            """{"kind":"error","message":"m"}""",
        ).forEach { assertThrows(IllegalArgumentException::class.java) { ScriptOptions.parse(it) } }
    }
}
