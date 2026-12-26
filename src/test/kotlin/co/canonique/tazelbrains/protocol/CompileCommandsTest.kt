// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.file.Path

class CompileCommandsTest {
    @Test
    fun readsBothForms() {
        val commands = CompileCommands.parse(
            """[{"directory":"/m","file":"lib/a.c","arguments":["cc","-Iinc","-I","other","-isystem","sys",
                "-DA=1","-D","B","-c","lib/a.c"],"output":"a.o"},
                {"directory":"/m","file":"b.c","command":"cc -c b.c"},
                {"directory":"/m","file":"c.c"},{"file":"d.c"},{"directory":"/m"},1,
                {"directory":"/m","file":"e.c","arguments":[]}]""",
        )
        assertEquals(listOf("lib/a.c", "b.c"), commands.map { it.file })
        assertEquals(listOf("inc", "other", "sys"), commands[0].includeDirectories())
        assertEquals(listOf("A=1", "B"), commands[0].definitions())
        assertEquals(Path.of("/m/lib/a.c"), commands[0].resolvedFile())
        assertEquals(listOf("cc", "-c", "b.c"), commands[1].arguments)
        assertEquals(emptyList<String>(), CompileCommand("/m", "a", listOf("cc", "-I"), null).includeDirectories())
        assertNull(CompileCommand("\u0000", "a", listOf("cc"), null).resolvedFile())
    }

    @Test
    fun refusesWhatIsNotADatabase() {
        listOf("{}", "[", "[".repeat(100_000)).forEach {
            assertThrows(IllegalArgumentException::class.java) { CompileCommands.parse(it) }
        }
    }

    @Test
    fun splitsACommandAsAShellWould() {
        assertEquals(
            listOf("cc", "a b", "c\"d\\e\\n", "f g", "", "h"),
            CompileCommands.splitCommand("""cc 'a b' "c\"d\\e\n" f\ g '' h"""),
        )
        assertEquals(listOf("open", "x y"), CompileCommands.splitCommand("open 'x y"))
        assertEquals(listOf("x y"), CompileCommands.splitCommand("\"x y"))
        assertEquals(listOf("a\\"), CompileCommands.splitCommand("a\\"))
        assertEquals(emptyList<String>(), CompileCommands.splitCommand("   "))
    }
}
