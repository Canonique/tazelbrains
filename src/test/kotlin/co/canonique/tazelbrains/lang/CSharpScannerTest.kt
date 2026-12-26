// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.lang

import org.junit.Assert.assertEquals
import org.junit.Test

class CSharpScannerTest {
    private fun tokens(text: String): List<Pair<CsToken, String>> = CSharpScanner(text).tokens()
        .filter { it.first != CsToken.WHITE_SPACE }
        .map { it.first to text.substring(it.second, it.third) }

    private fun single(text: String, kind: CsToken) = assertEquals(listOf(kind to text), tokens(text))

    @Test
    fun readsEveryPunctuationKind() {
        val expected = listOf(
            CsToken.LPAREN, CsToken.RPAREN, CsToken.LBRACE, CsToken.RBRACE, CsToken.LBRACKET, CsToken.RBRACKET,
            CsToken.DOT, CsToken.COMMA, CsToken.SEMICOLON, CsToken.OPERATOR, CsToken.BAD_CHARACTER,
        )
        assertEquals(expected, tokens("(){}[].,;=>`").map { it.first })
    }

    @Test
    fun tellsKeywordsFromNames() {
        assertEquals(
            listOf(CsToken.KEYWORD to "new", CsToken.IDENTIFIER to "CC", CsToken.IDENTIFIER to "@class"),
            tokens("new CC @class"),
        )
    }

    @Test
    fun readsComments() {
        assertEquals(
            listOf(CsToken.LINE_COMMENT to "// a", CsToken.BLOCK_COMMENT to "/* b\n c */"),
            tokens("// a\n/* b\n c */"),
        )
        single("/* never ends", CsToken.BLOCK_COMMENT)
        single("/*", CsToken.BLOCK_COMMENT)
    }

    @Test
    fun readsDirectivesOnlyAtTheStartOfALine() {
        assertEquals(listOf(CsToken.DIRECTIVE to "#r \"x.dll\""), tokens("  #r \"x.dll\""))
        assertEquals(CsToken.BAD_CHARACTER, tokens("a #r")[1].first)
    }

    @Test
    fun readsStringForms() {
        listOf(
            "\"a \\\" b\"",
            "\"\"",
            "@\"c:\\dir\"",
            "@\"say \"\"hi\"\"\"",
            "@\"\"\"x\"\"\"",
            "$\"n = {n} {{literal}}\"",
            "$\"{Name(\"in a hole\", '}')}\"",
            "$@\"a\n{b}\"",
            "@$\"{{}}\"",
            "\"\"\"raw \"quoted\" text\"\"\"",
            "\"\"\"\"with \"\"\" inside\"\"\"\"",
            "$\"\"\"{x}\"\"\"",
            "$$\"\"\"{ \"json\": {{x}} }\"\"\"",
            "\"utf8\"u8",
        ).forEach { single(it, CsToken.STRING) }
    }

    @Test
    fun endsBrokenLiteralsAtTheLineOrTheText() {
        assertEquals(listOf(CsToken.STRING to "\"open", CsToken.IDENTIFIER to "x"), tokens("\"open\nx"))
        assertEquals(listOf(CsToken.CHARACTER to "'a", CsToken.IDENTIFIER to "x"), tokens("'a\nx"))
        single("@\"open\nstill", CsToken.STRING)
        single("\"\"\"open", CsToken.STRING)
        single("$\"{open", CsToken.STRING)
        single("'", CsToken.CHARACTER)
    }

    @Test
    fun readsNumbersAndMemberAccessOnThem() {
        listOf("1", "0xFF_u", "0b10", "1.5e3", ".5", "10L").forEach { single(it, CsToken.NUMBER) }
        assertEquals(listOf(CsToken.NUMBER, CsToken.DOT, CsToken.IDENTIFIER), tokens("1.ToString").map { it.first })
    }

    @Test
    fun survivesDeeplyNestedInterpolation() {
        val hostile = "$\"{".repeat(50_000)
        val tokens = CSharpScanner(hostile).tokens()
        assertEquals(hostile.length, tokens.last().third)
    }

    @Test
    fun coversTheWholeText() {
        val text = "using X;\nCC.Executable(\"a\", new() { Sources = [\"a.c\"] });\n"
        val tokens = CSharpScanner(text).tokens()
        assertEquals(0, tokens.first().second)
        assertEquals(text.length, tokens.last().third)
        tokens.zipWithNext { a, b -> assertEquals(a.third, b.second) }
    }

    @Test
    fun theLexerGivesTheScannersTokens() {
        val text = "#r \"a\"\n// c\n/* d */ new X('y', 1.0) { a[0] = \"s\"; } `"
        val lexer = TazelScriptLexer()
        lexer.start(text)
        val seen = ArrayList<String>()
        while (lexer.tokenType != null) {
            assertEquals(0, lexer.state)
            seen += text.substring(lexer.tokenStart, lexer.tokenEnd)
            lexer.advance()
        }
        assertEquals(text, seen.joinToString(""))
        assertEquals(text, lexer.bufferSequence.toString())
        assertEquals(text.length, lexer.bufferEnd)
        assertEquals(CsToken.entries.size, CsToken.entries.map(TazelScriptLexer::elementTypeOf).toSet().size)
    }
}
