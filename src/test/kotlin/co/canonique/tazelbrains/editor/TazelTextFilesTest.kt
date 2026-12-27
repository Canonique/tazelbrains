// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.editor

import co.canonique.tazelbrains.TazelIcons
import co.canonique.tazelbrains.lang.TazelConfigFileType
import co.canonique.tazelbrains.lang.TazelConfigLanguage
import co.canonique.tazelbrains.lang.TazelIgnoreFileType
import co.canonique.tazelbrains.lang.TazelIgnoreLanguage
import co.canonique.tazelbrains.lang.TazelRegistriesFileType
import co.canonique.tazelbrains.lang.TazelRegistriesLanguage
import co.canonique.tazelbrains.lang.TazelScriptColors
import co.canonique.tazelbrains.lang.TazelTextColors
import co.canonique.tazelbrains.lang.TazelTextPsiFile
import com.intellij.codeInsight.highlighting.BraceMatchingUtil
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.editor.highlighter.EditorHighlighter
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.fileTypes.PlainTextFileType
import com.intellij.openapi.fileTypes.SyntaxHighlighterFactory
import com.intellij.testFramework.EditorTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import kotlin.random.Random

class TazelTextFilesTest : BasePlatformTestCase() {
    private fun typeOf(name: String) = FileTypeManager.getInstance().getFileTypeByFileName(name)

    private val types = listOf(TazelConfigFileType, TazelRegistriesFileType, TazelIgnoreFileType)

    fun testKnowsTheTextFilesByNameOnly() {
        for (type in types) {
            for (name in type.fileNames) assertSame(name, type, typeOf(name))
            assertSame(TazelIcons.ProjectFile, type.icon)
            assertTrue(type.description.isNotBlank())
            assertTrue(type.defaultExtension.isNotBlank())
            assertTrue(type.language.displayName.startsWith("Tazel "))
        }
        assertEquals(7, types.sumOf { it.fileNames.size })
        assertSame(PlainTextFileType.INSTANCE, typeOf("notes.txt"))
        assertSame(PlainTextFileType.INSTANCE, typeOf("tazel_options.txt.txt"))
        assertNotSame(TazelConfigFileType, typeOf("my_tazel_options.txt"))
        assertNotSame(TazelIgnoreFileType, typeOf("a.tazelignore"))

        val languages = listOf(TazelConfigLanguage, TazelRegistriesLanguage, TazelIgnoreLanguage)
        for ((type, language) in types.zip(languages)) {
            val file = myFixture.configureByText(type.fileNames.first(), "a") as TazelTextPsiFile
            assertSame(language, file.language)
            assertSame(type, file.fileType)
            assertEquals(type.name, file.toString())
        }
    }

    private fun highlights(name: String, text: String): Set<Any> {
        val file = myFixture.configureByText(name, text)
        val highlighter = SyntaxHighlighterFactory.getSyntaxHighlighter(file.language, project, file.virtualFile)
        val iterator = (myFixture.editor as EditorEx).highlighter.createIterator(0)
        val keys = LinkedHashSet<Any>()
        while (!iterator.atEnd()) {
            keys.addAll(highlighter.getTokenHighlights(iterator.tokenType))
            iterator.advance()
        }
        return keys
    }

    fun testHighlightsTheThreeSyntaxes() {
        val config = highlights(
            "tazel_custom.txt",
            "# c\n<# b #>\n.if true\na: s(\"x\") (\"y\" <1>) [ ] 1 true;\n.end\n.if a.b == ''\n{",
        )
        assertContainsElements(
            config,
            TazelScriptColors.LINE_COMMENT, TazelScriptColors.BLOCK_COMMENT, TazelScriptColors.DIRECTIVE,
            TazelScriptColors.KEYWORD, TazelTextColors.KEY, TazelScriptColors.OPERATOR, TazelScriptColors.STRING,
            TazelTextColors.PLACEHOLDER, TazelScriptColors.PARENTHESES, TazelScriptColors.BRACKETS,
            TazelScriptColors.NUMBER, TazelScriptColors.SEMICOLON, TazelScriptColors.DOT,
            TazelScriptColors.BAD_CHARACTER,
        )
        val registries = highlights("tazel_registries.txt", "1. portal-modules\n2. a\n  \"u\"")
        assertContainsElements(
            registries,
            TazelScriptColors.NUMBER,
            TazelScriptColors.DOT,
            TazelScriptColors.KEYWORD,
            TazelTextColors.KEY,
            TazelScriptColors.STRING,
        )
        val ignore = highlights(".tazelignore", "!a/*\n\\#\nregex:x\n")
        assertContainsElements(
            ignore,
            TazelScriptColors.OPERATOR,
            TazelScriptColors.STRING,
            TazelTextColors.WILDCARD,
            TazelTextColors.ESCAPE,
            TazelScriptColors.KEYWORD,
        )
    }

    private fun commented(name: String, text: String, action: String = IdeActions.ACTION_COMMENT_LINE): String {
        myFixture.configureByText(name, text)
        myFixture.performEditorAction(action)
        return myFixture.editor.document.text
    }

    fun testCommentsWithHashAndBlocks() {
        for (name in listOf("tazel_options.txt", "ferme_options.txt", "tazel_registries.txt", ".tazelignore")) {
            assertEquals(name, "#a\n", commented(name, "<caret>a\n"))
            assertEquals(name, "a\n", commented(name, "<caret>#a\n"))
        }
        // In .tazelignore a '#' is a comment only as the first character of its line.
        assertEquals("#  a\n#b", commented(".tazelignore", "<selection>  a\nb</selection>"))
        for (name in listOf("tazel_envs.txt", "tazel_registries.txt")) {
            val block = IdeActions.ACTION_COMMENT_BLOCK
            assertEquals(name, "x <#y#> z", commented(name, "x <selection>y</selection> z", block))
        }
    }

    fun testMatchesBracesOfConfigurationFiles() {
        val text = "a: (\"b\");\nc: [ \"d\" ];"
        myFixture.configureByText("tazel_custom.txt", text)
        val editor = myFixture.editor as EditorEx
        for (brace in listOf("(", "[")) {
            val iterator = editor.highlighter.createIterator(text.indexOf(brace))
            assertTrue(brace, BraceMatchingUtil.matchBrace(text, TazelConfigFileType, iterator, true))
        }
    }

    fun testClosesQuotesAsTheyAreTyped() {
        for (name in listOf("tazel_options.txt", "tazel_registries.txt")) {
            for (quote in listOf('"', '\'', '`')) {
                myFixture.configureByText(name, "a: <caret>")
                myFixture.type(quote)
                myFixture.checkResult("a: $quote<caret>$quote")
                // Typing the closing quote moves past it.
                myFixture.type("b$quote")
                myFixture.checkResult("a: ${quote}b$quote<caret>")
            }
        }
    }

    private fun folds(name: String, text: String): List<Pair<String, String>> {
        myFixture.configureByText(name, text)
        EditorTestUtil.buildInitialFoldingsInBackground(myFixture.editor)
        return myFixture.editor.foldingModel.allFoldRegions.sortedBy { it.startOffset }.map {
            it.placeholderText to myFixture.editor.document.text.substring(it.startOffset, it.endOffset)
        }
    }

    fun testFoldsConditionsBracketsAndComments() {
        val text = """
            # one
            # two

            # alone
            <# a
               b #>
            .if host_system.os == "linux" # why
            a: (
                "b" [ "x" ] );
            .if true
            .elif false
            .end
            .else
            .end
            .end
            .if a
        """.trimIndent()
        val folds = folds("tazel_custom.txt", text)
        assertEquals(
            listOf("#...", "<#...#>", " ... .end", "(...)", " ... .end"),
            folds.map { it.first },
        )
        assertEquals("# one\n# two", folds[0].second)
        // The condition of the .if stays in sight.
        assertTrue(folds[2].second, folds[2].second.startsWith("\na: (") && folds[2].second.endsWith(".else\n.end"))
        assertEquals("\n.elif false\n.end", folds[4].second)

        assertEquals(listOf("<#...#>"), folds("tazel_registries.txt", "<# a\n b #>\n1. (\n)").map { it.first })
        assertEquals(listOf("#..."), folds(".tazelignore", "# a\n# b\n[\n]\n").map { it.first })
    }

    private fun tokens(highlighter: EditorHighlighter): List<String> {
        val iterator = highlighter.createIterator(0)
        val tokens = ArrayList<String>()
        while (!iterator.atEnd()) {
            tokens.add("${iterator.start} ${iterator.end} ${iterator.tokenType}")
            iterator.advance()
        }
        return tokens
    }

    // The editor lexes again only around an edit; what it then holds must be what a lexer reads from the start.
    fun testHighlightsTheSameAfterEditsAsFromTheStart() {
        val pieces = listOf(
            " ", "\n", "#", "<#", "#>", "<", ">", "\"", "'", "\\", ".", ".if ", "include:", "regex:", ":", ";",
            "(", "[", "]", "!", "a", "s", "/", "*", "1",
        )
        val random = Random(20261227)
        fun piece() = pieces[random.nextInt(pieces.size)]
        for (type in types) {
            val start = (0..<60).joinToString("") { piece() }
            val file = myFixture.configureByText(type.fileNames.first(), start)
            val editor = myFixture.editor as EditorEx
            val document = editor.document
            repeat(600) { step ->
                WriteCommandAction.runWriteCommandAction(project) {
                    val from = random.nextInt(document.textLength + 1)
                    if (random.nextInt(5) < 2 || document.textLength > 200) {
                        document.deleteString(from, minOf(document.textLength, from + 1 + random.nextInt(4)))
                    } else {
                        document.insertString(from, piece())
                    }
                }
                val fresh = EditorHighlighterFactory.getInstance().createEditorHighlighter(project, file.virtualFile)
                fresh.setText(document.charsSequence)
                assertEquals(
                    "${type.name}, edit $step: ${document.text}",
                    tokens(fresh),
                    tokens(editor.highlighter),
                )
            }
        }
    }
}
