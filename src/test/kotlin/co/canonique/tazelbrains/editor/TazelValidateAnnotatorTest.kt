// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.editor

import co.canonique.tazelbrains.TazelPlatformTestCase
import co.canonique.tazelbrains.settings.TazelApplicationSettings
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerImpl
import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.util.ProgressIndicatorBase
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiManager
import com.intellij.testFramework.fixtures.impl.CodeInsightTestFixtureImpl
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

class TazelValidateAnnotatorTest : TazelPlatformTestCase() {
    private fun document(file: VirtualFile) = FileDocumentManager.getInstance().getDocument(file)!!

    private fun errors(file: VirtualFile): List<HighlightInfo> {
        val psiFile = PsiManager.getInstance(project).findFile(file)!!
        val editor = EditorFactory.getInstance().createEditor(document(file), project, file, false)
        return try {
            CodeInsightTestFixtureImpl.instantiateAndRun(psiFile, editor, IntArray(0), false)
                .filter { it.severity == HighlightSeverity.ERROR }
        } finally {
            EditorFactory.getInstance().releaseEditor(editor)
        }
    }

    private fun marked(info: HighlightInfo, file: VirtualFile) =
        document(file).text.substring(info.startOffset, info.endOffset)

    private fun diagnostic(file: String, line: Int, column: Int, width: Int, message: String = "wrong") =
        """{"kind":"diagnostic","code":"E0404","message":"$message","file":"$file",""" +
            """"line":$line,"column":$column,"width":$width,"label":"here","help":"write \"<x>\""}"""

    fun testMarksTheReportedPlaceWithMessageAndHelp() {
        val file = write("tazel_envs.txt", "a: 'x';\n  b: abc;\n")
        fake.answer("envs", diagnostic("tazel_envs.txt", 2, 6, 3, "expected the value of b"), exit = 1)

        val error = errors(file).single()

        assertEquals("abc", marked(error, file))
        assertEquals("expected the value of b (E0404)", error.description)
        val toolTip = error.toolTip!!
        assertTrue(toolTip, "Help: write &quot;&lt;x&gt;&quot;" in toolTip)
        assertEquals(listOf("--message-format=jsonl envs validate --local --nooptions"), fake.calls())
    }

    fun testRunsTheCommandOfTheKindAndNoneForTheFerme() {
        for (name in listOf("tazel_options.txt", "tazel_custom.txt", "tazel_registries.txt", ".tazelignore")) {
            assertEmpty(errors(write(name, "a\n")))
        }
        assertEmpty(errors(write("ferme_options.txt", "a\n")))
        assertEmpty(errors(write("ferme_worker_options.txt", "a\n")))
        assertEmpty(errors(write("notes.txt", "a\n")))

        assertEquals(
            listOf(
                "options validate --local",
                "custom-cmds validate --local",
                "log registries",
                "ignore validate",
            ).map { "--message-format=jsonl $it --nooptions" },
            fake.calls(),
        )
    }

    fun testLeavesOutTheProblemsOfOtherFiles() {
        val file = write("sub/tazel_envs.txt", "abc\n")
        write("sub/included.txt", "abc\n")
        write("tazel_envs.txt", "abc\n")
        val others = listOf(
            "included.txt",
            moduleRoot.resolve("tazel_envs.txt").toString(),
            "../tazel_envs.txt",
            "missing.txt",
            "//server/share/tazel_envs.txt",
        )
        val here = moduleRoot.resolve("sub/tazel_envs.txt").toString()
        fake.answer(
            "envs",
            (others.map { diagnostic(it, 1, 1, 1, "other") } + diagnostic(here, 1, 2, 1, "here")).joinToString("\n"),
            exit = 1,
        )

        assertEquals(listOf("here (E0404)"), errors(file).map { it.description })
    }

    fun testKeepsToTheTextWhateverPlacesAreNamed() {
        val file = write("tazel_custom.txt", "abc\nde\n")
        fake.answer(
            "custom-cmds",
            listOf(
                diagnostic("tazel_custom.txt", 1, 4, 1, "after the line"),
                diagnostic("tazel_custom.txt", 2, 2, 2_000_000_000, "wide"),
                diagnostic("tazel_custom.txt", 9, 1, 1, "no such line"),
                diagnostic("tazel_custom.txt", 0, 1, 1, "no line"),
                diagnostic("tazel_custom.txt", 1, -5, -5, "x".repeat(100_000)),
                """{"kind":"error","code":"E0500","message":"no place"}""",
            ).joinToString("\n"),
            exit = 1,
        )

        val errors = errors(file).sortedBy { it.description }

        assertEquals(3, errors.size)
        val (after, wide, long) = errors
        assertEquals(3 to 3, after.startOffset to after.endOffset)
        assertTrue(after.isAfterEndOfLine)
        assertEquals("e", marked(wide, file))
        assertEquals("a", marked(long, file).take(1))
        assertTrue(long.description.length < 1100)
    }

    fun testRunsNothingInAnUntrustedProject() {
        val file = write("tazel_options.txt", "a\n")
        fake.answer("options", diagnostic("tazel_options.txt", 1, 1, 1), exit = 1)
        distrust()

        assertEmpty(errors(file))
        assertEmpty(fake.calls(withVersion = true))
    }

    fun testSaysNothingWithoutATazel() {
        val file = write("tazel_options.txt", "a\n")
        TazelApplicationSettings.getInstance().state.tazelPath = moduleRoot.resolve("no-tazel").toString()

        assertEmpty(errors(file))
        assertEmpty(fake.calls(withVersion = true))
    }

    // A `tazel` that notes its process and does not end.
    private fun hang() = fake.script("options", "echo \$\$ > \"\$dir/pid\"\nsleep 60")

    private val pid get() = fake.path.resolveSibling("pid")

    private fun waitForTheEndOfTazel() = waitFor("tazel still runs") {
        !ProcessHandle.of(Files.readString(pid).trim().toLong()).map(ProcessHandle::isAlive).orElse(false)
    }

    fun testEndsTazelAtTheTimeLimit() {
        val file = write("tazel_options.txt", "a\n")
        hang()
        val started = TimeSource.Monotonic.markNow()
        val found = ApplicationManager.getApplication().executeOnPooledThread<Int> {
            runBlocking { TazelTextCheck.problems(project, file.toNioPath(), 5.seconds).size }
        }
        waitFor("the check did not end") { found.isDone }

        assertEquals(0, found.get())
        assertTrue("${started.elapsedNow()}", started.elapsedNow() < 40.seconds)
        waitForTheEndOfTazel()
    }

    fun testEndsTazelWhenTheIdeCancels() {
        val file = write("tazel_options.txt", "a\n")
        hang()
        val annotator = TazelValidateAnnotator()
        val request = annotator.collectInformation(PsiManager.getInstance(project).findFile(file)!!)!!
        val indicator = ProgressIndicatorBase()
        val cancelled = CompletableFuture<Boolean>()
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                ProgressManager.getInstance().runProcess({ annotator.doAnnotate(request) }, indicator)
                cancelled.complete(false)
            } catch (_: ProcessCanceledException) {
                cancelled.complete(true)
            } catch (error: Throwable) {
                cancelled.completeExceptionally(error)
            }
        }
        waitFor("tazel did not start") { Files.exists(pid) && Files.size(pid) > 0 }
        indicator.cancel()

        waitFor("the annotator did not end") { cancelled.isDone }
        assertTrue(cancelled.get())
        waitForTheEndOfTazel()
    }

    fun testChecksUnsavedTextOnlyOnceItIsSaved() {
        val file = write("tazel_options.txt", "a\n")
        fake.answer("options", diagnostic("tazel_options.txt", 1, 1, 1), exit = 1)
        val document = document(file)
        assertEquals(1, errors(file).size)
        WriteCommandAction.runWriteCommandAction(project) { document.insertString(0, "b") }
        val calls = fake.calls().size

        assertEmpty(errors(file))
        assertEquals(calls, fake.calls().size)

        val psiFile = PsiManager.getInstance(project).findFile(file)!!
        val daemon = DaemonCodeAnalyzer.getInstance(project) as DaemonCodeAnalyzerImpl
        assertTrue(daemon.isErrorAnalyzingFinished(psiFile))
        WriteCommandAction.runWriteCommandAction(project) {
            FileDocumentManager.getInstance().saveDocument(document)
        }

        assertFalse("saving did not restart the daemon", daemon.isErrorAnalyzingFinished(psiFile))
        assertEquals(1, errors(file).size)
    }
}
