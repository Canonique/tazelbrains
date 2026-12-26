// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TargetDeclarationsTest {
    private val text = """
        CC.StaticLibrary("util", new() { Sources = ["util.c"] });
        CC . Executable /* here */ (
            "hello", new() { Deps = [":util"] });
        ObjectiveC.Test("t", new());
        Zig.Module("m", new());
    """.trimIndent()

    @Test
    fun findsDeclarationsOfEveryShape() {
        val found = TargetDeclarations.find(text)
        assertEquals(
            listOf("CC.StaticLibrary util", "CC.Executable hello", "ObjectiveC.Test t", "Zig.Module m"),
            found.map { "${it.qualifiedKind} ${it.name}" },
        )
        assertEquals("\"hello\"", text.substring(found[1].nameStart, found[1].nameEnd))
        assertEquals(listOf(false, true, false, false), found.map { it.isExecutable })
        assertEquals(listOf(false, false, true, false), found.map { it.isTest })
    }

    @Test
    fun ignoresWhatIsNotADeclaration() {
        listOf(
            "Some.CC.Executable(\"a\", new());",
            "CC.Other(\"a\");",
            "CC.Executable(name, new());",
            "CC.Executable(\$\"a{n}\", new());",
            "CC.Executable(\"a\\n\", new());",
            "CC.Executable(\"\", new());",
            "CC.Executable(@\"a\", new());",
            "// CC.Executable(\"a\")",
            "\"CC.Executable(\\\"a\\\")\"",
            "CC.Executable",
            "1.Executable(\"a\")",
            "CC Executable(\"a\")",
            "CC.1(\"a\")",
            "CC.Executable[\"a\"]",
        ).forEach { assertEquals(it, emptyList<TargetDeclaration>(), TargetDeclarations.find(it)) }
    }

    @Test
    fun findsTheDeclarationUnderAnOffset() {
        assertEquals("util", TargetDeclarations.at(text, text.indexOf("util"))?.name)
        assertNull(TargetDeclarations.at(text, 0))
    }
}
