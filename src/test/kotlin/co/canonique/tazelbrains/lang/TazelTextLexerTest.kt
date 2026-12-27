// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.lang

import com.intellij.lexer.Lexer
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import kotlin.random.Random

class TazelTextLexerTest {
    private data class Lexed(val type: String, val text: String, val start: Int, val state: Int)

    private fun lex(lexer: Lexer, text: String, from: Int = 0, state: Int = 0, end: Int = text.length): List<Lexed> {
        lexer.start(text, from, end, state)
        val tokens = ArrayList<Lexed>()
        var position = from
        while (true) {
            val type = lexer.tokenType ?: break
            // The message is built only on failure: the text of the long lines is large.
            if (position != lexer.tokenStart || lexer.tokenEnd <= lexer.tokenStart) {
                fail("a gap or an empty token at $position of $text")
            }
            val name = type.toString().substringAfterLast('.')
            tokens.add(Lexed(name, text.substring(lexer.tokenStart, lexer.tokenEnd), lexer.tokenStart, lexer.state))
            position = lexer.tokenEnd
            lexer.advance()
        }
        if (position != end) fail("$position of $end characters of $text")
        return tokens
    }

    // "KEY platform", without the whitespace.
    private fun tokens(lexer: Lexer, text: String): List<String> =
        lex(lexer, text).filter { it.type != "WHITE_SPACE" }.map { "${it.type} ${it.text}" }

    private fun config(text: String) = tokens(TazelConfigLexer(), text)

    private fun registries(text: String) = tokens(TazelRegistriesLexer(), text)

    private fun ignore(text: String) = tokens(TazelIgnoreLexer(), text)

    @Test
    fun readsEntriesOfTheConfigurationFiles() {
        assertEquals(
            listOf(
                "KEY platform", "COLON :", "NAME linux-amd64", "SEMICOLON ;",
                "KEY sandboxing-with-microvm", "COLON :", "KEYWORD true", "SEMICOLON ;",
                "KEY microvm-cpus", "COLON :", "NUMBER 4", "SEMICOLON ;",
                "KEY working-set", "COLON :", "LBRACKET [", "STRING \"a\"", "STRING 'b'", "RBRACKET ]",
            ),
            config(
                "platform: linux-amd64;\nsandboxing-with-microvm: true;\nmicrovm-cpus: 4;\nworking-set: [ \"a\" 'b' ]",
            ),
        )
        assertEquals(
            listOf(
                "KEY dev", "KEY server", "COLON :", "KEYWORD s", "LPAREN (", "STRING `npm run`", "RPAREN )",
                "LPAREN (", "STRING \"echo\"", "PLACEHOLDER <1>", "PLACEHOLDER <*>", "PLACEHOLDER <191>",
                "RPAREN )", "SEMICOLON ;", "KEY b", "COLON :", "NAME s",
            ),
            config("dev server: s(`npm run`)\n  (\"echo\" <1> <*> <191>);\nb: s"),
        )
        // No escapes: a backslash does not keep a quote; a string runs over lines and over '#'.
        assertEquals(
            listOf("KEY a", "COLON :", "STRING \"b\\\"", "NAME c", "STRING \" # <#\n d\"", "SEMICOLON ;"),
            config("a: \"b\\\" c\" # <#\n d\";"),
        )
        // Letters and digits of any script make names, as in .NET.
        assertEquals(listOf("KEY örnek-ß٣"), config("örnek-ß٣"))
    }

    @Test
    fun readsCommentsOfTheConfigurationFiles() {
        assertEquals(
            listOf("LINE_COMMENT # a \"b", "BLOCK_COMMENT <# c\n .if #>", "KEY .if", "KEY d", "LINE_COMMENT #>"),
            config("# a \"b\n<# c\n .if #> .if\nd #>"),
        )
        assertEquals(listOf("KEY a", "BLOCK_COMMENT <# never\nclosed"), config("a <# never\nclosed"))
        assertEquals(listOf("BLOCK_COMMENT <#"), config("<#"))
        assertEquals(listOf("BLOCK_COMMENT <#>x"), config("<#>x"))
    }

    @Test
    fun readsDirectivesAndTheirConditions() {
        assertEquals(
            listOf(
                "DIRECTIVE .if", "KEYWORD host_system", "DOT .", "NAME os", "OPERATOR ==", "STRING \"linux\"",
                "OPERATOR &&", "OPERATOR !", "KEYWORD defined", "LPAREN (", "STRING 'CI#'", "RPAREN )",
                "OPERATOR ||", "LPAREN (", "KEYWORD env", "LPAREN (", "STRING `X`", "RPAREN )", "OPERATOR !=",
                "KEYWORD target_system", "DOT .", "NAME arch", "RPAREN )", "LINE_COMMENT # why",
                "KEY platform", "COLON :", "NAME a", "SEMICOLON ;", "DIRECTIVE .elif", "KEYWORD false",
                "DIRECTIVE .else", "DIRECTIVE .end",
            ),
            config(
                "  .if host_system.os == \"linux\" && !defined('CI#') || (env(`X`) != target_system.arch) # why\n" +
                    "platform: a;\n.elif false\n.else\n.end",
            ),
        )
        assertEquals(
            listOf(
                "DIRECTIVE .include",
                "STRING \"a b#\"",
                "DIRECTIVE .import",
                "STRING <x/y>",
                "DIRECTIVE .pragma",
                "KEYWORD once",
                "DIRECTIVE .nonsense",
                "NAME x",
            ),
            config(".include \"a b#\"\n.import <x/y>\n.pragma once\n.nonsense x"),
        )
        // A directive ends with its line, and so does a string in it; "<#" is no block comment there.
        assertEquals(
            listOf(
                "DIRECTIVE .if", "STRING \"open", "KEY a", "COLON :",
                "DIRECTIVE .if", "NAME x", "BAD_CHARACTER <", "LINE_COMMENT # c #>",
                "KEY b",
            ),
            config(".if \"open\na:\n.if x <# c #>\nb"),
        )
        assertEquals(
            listOf(
                "DIRECTIVE .include",
                "BAD_CHARACTER <a",
                "LINE_COMMENT #b>",
                "DIRECTIVE .include",
                "BAD_CHARACTER x",
            ),
            config(".include <a#b>\n.include x"),
        )
        assertEquals(
            listOf("DIRECTIVE .if", "BAD_CHARACTER =", "BAD_CHARACTER &", "BAD_CHARACTER |", "BAD_CHARACTER ;"),
            config(".if = & | ;"),
        )
    }

    @Test
    fun marksWhatTheConfigurationLexerCannotTake() {
        assertEquals(
            listOf(
                "BAD_CHARACTER <0>", "BAD_CHARACTER <192>", "BAD_CHARACTER <01>", "BAD_CHARACTER <x>",
                "BAD_CHARACTER <1", "NUMBER 2", "BAD_CHARACTER <>", "BAD_CHARACTER <", "BAD_CHARACTER {",
                "BAD_CHARACTER 😀",
            ),
            config("a:<0> <192> <01> <x> <1 2 <> < { 😀").drop(2),
        )
        assertEquals(listOf("KEY a", "COLON :", "STRING 'never\nclosed"), config("a: 'never\nclosed"))
        // A '.' with something before it on its line, or without a letter after it, is part of a name.
        assertEquals(listOf("KEY a", "KEY .if", "KEY .5", "KEY ..if"), config("a .if\n.5\n..if"))
    }

    @Test
    fun readsRegistries() {
        assertEquals(
            listOf(
                "LINE_COMMENT # first", "NUMBER 1", "DOT .", "KEYWORD portal-modules", "NUMBER 2", "DOT .",
                "KEY my_own-1", "STRING \"https://x/#\"", "BLOCK_COMMENT <# a\r\nb #>", "NUMBER 3", "DOT .",
                "STRING 'Title Case'", "STRING `https://y`", "LINE_COMMENT # last",
            ),
            registries(
                "# first\r\n1. portal-modules\n2. my_own-1\n  \"https://x/#\"\n<# a\r\nb #>\n" +
                    "3. 'Title Case'\n\t`https://y` # last",
            ),
        )
        // A string ends with its line; other letters and other spaces are no part of the syntax.
        assertEquals(
            listOf(
                "STRING \"open",
                "KEY a",
                "BAD_CHARACTER é",
                "BAD_CHARACTER \u00A0",
                "BAD_CHARACTER <",
                "BAD_CHARACTER 😀",
                "BLOCK_COMMENT <# x",
            ),
            registries("\"open\na é\u00A0< 😀 <# x"),
        )
    }

    @Test
    fun readsIgnoreRules() {
        assertEquals(
            listOf(
                "LINE_COMMENT # c", "STRING  # pattern", "OPERATOR !", "STRING keep me", "OPERATOR /",
                "OPERATOR /", "WILDCARD **", "OPERATOR /", "WILDCARD *", "STRING .o", "WILDCARD ?",
                "WILDCARD [a-z]", "WILDCARD []]", "STRING [", "STRING x",
            ),
            ignore("# c\n # pattern\n!keep me/  \n/**/*.o?[a-z][]][x"),
        )
        assertEquals(
            listOf("ESCAPE \\#", "ESCAPE \\ ", "STRING a", "ESCAPE \\ ", "STRING \\", "OPERATOR /", "WILDCARD [!\\]]"),
            ignore("\\#\\ \na\\   \n\\/[!\\]]"),
        )
        assertEquals(
            listOf(
                "KEYWORD pragma:once", "BAD_CHARACTER pragma:twice", "KEYWORD include:", "STRING \"a b\"",
                "KEYWORD import:", "STRING <x>", "KEYWORD include:", "BAD_CHARACTER 'x'", "KEYWORD import:",
                "BAD_CHARACTER \"x\" ", "KEYWORD include:", "BAD_CHARACTER \"\"", "KEYWORD regex:",
                "REGEX a[#/ ", "KEYWORD !regex:", "REGEX ^b$", "KEYWORD regex:",
            ),
            ignore(
                "pragma:once\npragma:twice\ninclude:\"a b\"\nimport:<x>\ninclude:'x'\nimport:\"x\" \n" +
                    "include:\"\"\nregex:a[#/ \n!regex:^b$\r\nregex:",
            ),
        )
        assertEquals(listOf("STRING  include:x", "STRING a", "WILDCARD [b]"), ignore(" include:x\r\na[b]"))
    }

    private val lexers: List<() -> TazelTextLexer> =
        listOf(::TazelConfigLexer, ::TazelRegistriesLexer, ::TazelIgnoreLexer)

    // Lexing from the start of every token, with its state, gives the tokens that follow.
    private fun assertRestartable(create: () -> TazelTextLexer, text: String, reused: Lexer) {
        val whole = lex(create(), text)
        whole.forEachIndexed { index, token ->
            val again = lex(reused, text, token.start, token.state)
            assertEquals("restart at ${token.start} of $text", whole.drop(index), again)
        }
    }

    private val pieces = listOf(
        " ", "  ", "\t", "\n", "\n", "\n", "\r\n", "\r", "#", "<#", "#>", "<", ">", "\"", "'", "`", "\\", ".",
        ".if", ".include", ".end", ".pragma once", ":", ";", "(", ")", "[", "]", "!", "=", "==", "&&", "|", "/",
        "*", "**", "?", "-", "_", "<1>", "<*>", "a", "s", "true", "7", "ö", "😀", "\uD83D", "\u0000", "\u0085",
        "\u00A0", "\u001C", "pragma:", "once", "include:", "import:", "regex:", "!regex:", "portal-modules",
    )

    private fun randomText(random: Random): String =
        (0..<random.nextInt(40)).joinToString("") { pieces[random.nextInt(pieces.size)] }

    @Test
    fun coversEveryCharacterOfAnyTextAndRestartsAtAnyToken() {
        val random = Random(20261227)
        repeat(3000) {
            val text = randomText(random)
            for (create in lexers) {
                val reused = create()
                assertRestartable(create, text, reused)
                // Any offset, as the start of a range and as its end: nothing fails and nothing is left out.
                val cut = random.nextInt(text.length + 1)
                lex(reused, text, from = cut)
                lex(reused, text, end = cut)
            }
        }
    }

    @Test(timeout = 20_000)
    fun doesNotSlowDownOnLongLines() {
        val long = 100_000
        for (create in lexers) {
            for (piece in listOf("[", "<", "[/", "a/", "* ", "\"", ".", " .a")) {
                lex(create(), piece.repeat(long))
            }
        }
    }
}
