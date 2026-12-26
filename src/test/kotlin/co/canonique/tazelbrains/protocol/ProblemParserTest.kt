// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.protocol

import org.junit.Assert.assertEquals
import org.junit.Test

class ProblemParserTest {
    private fun compiler(text: String) = ProblemParser.fromCompilerOutput(text)

    @Test
    fun readsGccAndClangDiagnostics() {
        assertEquals(
            listOf(
                Problem("main.c", 3, 30, Severity.ERROR, "expected ';'"),
                Problem("/a/b.c", 7, null, Severity.WARNING, "unused"),
                Problem("x.h", 1, 2, Severity.INFO, "here"),
                Problem("C:\\x\\y.c", 4, 1, Severity.ERROR, "bad"),
            ),
            compiler(
                "main.c:3:30: error: expected ';'\r\n  int x = 1\n/a/b.c:7: warning: unused\n" +
                    "x.h:1:2: note: here\nC:\\x\\y.c:4:1: fatal error: bad\n1 error generated.",
            ),
        )
    }

    @Test
    fun readsLinkerAndMsvcDiagnostics() {
        assertEquals(
            listOf(
                Problem("/abs/main.c", 2, null, Severity.ERROR, "undefined reference to `f'"),
                Problem("main.cpp", 4, 9, Severity.ERROR, "undeclared", "C2065"),
                Problem("main.cpp", 8, null, Severity.WARNING, "deprecated", null),
            ),
            compiler(
                "/abs/main.c:2:(.text+0x10): undefined reference to `f'\n" +
                    "main.cpp(4,9): error C2065: undeclared\nmain.cpp(8): warning : deprecated",
            ),
        )
    }

    @Test
    fun readsNothingElseAndEachProblemOnce() {
        assertEquals(emptyList<Problem>(), compiler(""))
        assertEquals(emptyList<Problem>(), compiler("collect2: error: ld returned 1\nmain.c:0: error: zero"))
        assertEquals(emptyList<Problem>(), compiler("a.c:99999999999: error: x\n" + "y".repeat(5000)))
        assertEquals(1, compiler("a.c:1: error: x\na.c:1: error: x").size)
        val many = (1..1000).joinToString("\n") { "a.c:$it: error: x" }
        assertEquals(ProblemParser.MAX_PROBLEMS, compiler(many).size)
    }

    @Test
    fun readsEveryPlaceOfATazelError() {
        val error = TazelMessage.Error(
            "E0500",
            "BUILD.csx:3:9: CS1525: Invalid term\nBUILD.csx:2: //:x depends on //:nope\n" +
                "lib/BUILD.csx: 2: Exception: boom\nand a line without a place\nBUILD.csx:0: zero",
            null,
        )
        assertEquals(
            listOf(
                Problem("BUILD.csx", 3, 9, Severity.ERROR, "Invalid term", "CS1525"),
                Problem("BUILD.csx", 2, null, Severity.ERROR, "//:x depends on //:nope", "E0500"),
                Problem("lib/BUILD.csx", 2, null, Severity.ERROR, "Exception: boom", "E0500"),
            ),
            ProblemParser.fromMessage(error),
        )
    }

    @Test
    fun readsDiagnosticsWithAPlace() {
        fun diagnostic(file: String?, line: Int?, column: Int?) =
            ProblemParser.fromMessage(TazelMessage.Diagnostic("E2", "m", file, line, column, null, null, null))
        assertEquals(listOf(Problem("f", 1, 2, Severity.ERROR, "m", "E2")), diagnostic("f", 1, 2))
        assertEquals(listOf(Problem("f", 1, null, Severity.ERROR, "m", "E2")), diagnostic("f", 1, 0))
        assertEquals(emptyList<Problem>(), diagnostic(null, 1, 2))
        assertEquals(emptyList<Problem>(), diagnostic("f", null, 2))
    }

    @Test
    fun readsTheOutputOfActions() {
        val output = "a.c:1:1: warning: w"
        assertEquals(1, ProblemParser.fromMessage(TazelMessage.Action(1, 1, "d", output)).size)
        assertEquals(1, ProblemParser.fromMessage(TazelMessage.ActionFailed("d", emptyList(), output)).size)
        assertEquals(0, ProblemParser.fromMessage(TazelMessage.Action(1, 1, "d", null)).size)
        assertEquals(0, ProblemParser.fromMessage(TazelMessage.Status("a.c:1: error: x")).size)
    }
}
