// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.editor

import co.canonique.tazelbrains.TazelIcons
import co.canonique.tazelbrains.lang.TazelScriptColors
import co.canonique.tazelbrains.lang.TazelScriptFile
import co.canonique.tazelbrains.lang.TazelScriptFileType
import co.canonique.tazelbrains.lang.TazelScriptHighlighter
import co.canonique.tazelbrains.lang.TazelScriptHighlighterFactory
import co.canonique.tazelbrains.lang.TazelScriptLanguage
import co.canonique.tazelbrains.lang.TazelTokenTypes
import com.intellij.codeInsight.highlighting.BraceMatchingUtil
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.testFramework.EditorTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class TazelLanguageTest : BasePlatformTestCase() {
    private fun typeOf(name: String) = FileTypeManager.getInstance().getFileTypeByFileName(name)

    fun testKnowsProjectFilesByNameOnly() {
        assertSame(TazelScriptFileType, typeOf("MODULE.csx"))
        assertSame(TazelScriptFileType, typeOf("BUILD.csx"))
        assertNotSame(TazelScriptFileType, typeOf("script.csx"))
        assertNotSame(TazelScriptFileType, typeOf("build.sh"))

        val file = myFixture.configureByText("MODULE.csx", "Module(\"demo\");") as TazelScriptFile
        assertSame(TazelScriptLanguage, file.language)
        assertSame(TazelScriptFileType, file.fileType)
        assertTrue(file.isModuleFile)
        assertEquals("Tazel project file", file.toString())
        assertEquals("Tazel project file (C# script)", TazelScriptLanguage.displayName)
        assertTrue(TazelScriptLanguage.isCaseSensitive)
        assertEquals("csx", TazelScriptFileType.defaultExtension)
        assertEquals("Tazel Project File", TazelScriptFileType.name)
        assertTrue(TazelScriptFileType.description.isNotBlank())
        assertEquals(setOf("MODULE.csx", "BUILD.csx"), TazelScriptFileType.fileNames)
        assertNotNull(TazelScriptFileType.icon)
        assertTrue(TazelIcons.Tazel.iconWidth > 0)
        assertTrue(TazelIcons.ToolWindow.iconWidth > 0)
    }

    fun testHighlightsItsTokens() {
        val highlighter = TazelScriptHighlighterFactory().getSyntaxHighlighter(project, null)
        assertTrue(highlighter is TazelScriptHighlighter)

        myFixture.configureByText("BUILD.csx", "#r \"x\"\n// c\n/* b */ new T('c', 1) { a[0].b = \"s\"; } `")
        val iterator = (myFixture.editor as EditorEx).highlighter.createIterator(0)
        val keys = LinkedHashSet<Any>()
        while (!iterator.atEnd()) {
            keys.addAll(highlighter.getTokenHighlights(iterator.tokenType))
            iterator.advance()
        }
        val expected = listOf(
            TazelScriptColors.DIRECTIVE, TazelScriptColors.LINE_COMMENT, TazelScriptColors.BLOCK_COMMENT,
            TazelScriptColors.KEYWORD, TazelScriptColors.STRING, TazelScriptColors.NUMBER,
            TazelScriptColors.PARENTHESES, TazelScriptColors.BRACES, TazelScriptColors.BRACKETS,
            TazelScriptColors.DOT, TazelScriptColors.COMMA, TazelScriptColors.SEMICOLON,
            TazelScriptColors.OPERATOR, TazelScriptColors.BAD_CHARACTER,
        )
        assertContainsElements(keys, expected)
        assertEmpty(highlighter.getTokenHighlights(TazelTokenTypes.IDENTIFIER))
    }

    fun testCommentsLinesAndBlocks() {
        myFixture.configureByText("BUILD.csx", "<caret>var x = 1;")
        myFixture.performEditorAction(IdeActions.ACTION_COMMENT_LINE)
        myFixture.checkResult("//var x = 1;")

        myFixture.configureByText("BUILD.csx", "var x = <selection>1</selection>;")
        myFixture.performEditorAction(IdeActions.ACTION_COMMENT_BLOCK)
        myFixture.checkResult("var x = /*1*/;")
    }

    fun testMatchesBraces() {
        val text = "Module(new() { A = [1] });"
        myFixture.configureByText("BUILD.csx", text)
        val editor = myFixture.editor as EditorEx
        fun matchOf(offset: Int): Boolean {
            val iterator = editor.highlighter.createIterator(offset)
            return BraceMatchingUtil.matchBrace(text, TazelScriptFileType, iterator, true)
        }
        listOf("(new", "{", "[").forEach { assertTrue(it, matchOf(text.indexOf(it))) }
    }

    fun testFoldsBracketsAndComments() {
        myFixture.configureByText(
            "BUILD.csx",
            """
            // one
            // two

            // alone
            /* a
               b */
            CC.Executable("a", new()
            {
                Sources = [
                    "a.c",
                ],
                Deps = [":b"],
            });
            }
            """.trimIndent(),
        )
        EditorTestUtil.buildInitialFoldingsInBackground(myFixture.editor)
        val folds = myFixture.editor.foldingModel.allFoldRegions.sortedBy { it.startOffset }
        assertEquals(listOf("//...", "/*...*/", "(...)", "{...}", "[...]"), folds.map { it.placeholderText })
        assertTrue(folds.all { it.isExpanded })
    }

    fun testMarksDeclarationsInTheGutter() {
        myFixture.addFileToProject("MODULE.csx", "")
        val file = myFixture.addFileToProject(
            "BUILD.csx",
            "CC.Executable(\"app\", new());\nCC.Test(\"app_test\", new());\nCC.StaticLibrary(\"lib\", new());\n",
        )
        myFixture.configureFromExistingVirtualFile(file.virtualFile)

        val tooltips = myFixture.findAllGutters().mapNotNull { it.tooltipText }

        assertContainsElements(tooltips, "tazel run //:app", "tazel test //:app_test", "tazel build //:lib")
    }

    fun testFindsDeclarationsAndTheirModule() {
        myFixture.addFileToProject("MODULE.csx", "")
        val file = myFixture.addFileToProject("a/b/BUILD.csx", "CC.Executable(\"app\", new());\n")
        myFixture.configureFromExistingVirtualFile(file.virtualFile)
        val name = file.findElementAt(file.text.indexOf("\"app\""))!!

        assertEquals("//a/b:app", TazelDeclarations.at(name)?.label.toString())
        assertNull(TazelDeclarations.at(file.findElementAt(0)!!))
        assertNull(TazelDeclarations.at(file))
    }

    fun testDeclaresNothingWithoutAModuleOrInAnotherFile() {
        val build = myFixture.addFileToProject("x/BUILD.csx", "CC.Executable(\"app\", new());\n")
        assertNull(TazelDeclarations.at(build.findElementAt(build.text.indexOf("\"app\""))!!))
        val module = myFixture.addFileToProject("MODULE.csx", "CC.Executable(\"app\", new());\n") as TazelScriptFile
        assertEmpty(TazelDeclarations.of(module))
    }
}
