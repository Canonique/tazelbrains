// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.editor

import co.canonique.tazelbrains.TazelBundle
import co.canonique.tazelbrains.TazelUntrustedException
import co.canonique.tazelbrains.cli.TazelCli
import co.canonique.tazelbrains.cli.TazelInvocation
import co.canonique.tazelbrains.cli.TazelUnavailableException
import co.canonique.tazelbrains.model.TazelModuleRoot
import co.canonique.tazelbrains.protocol.TazelMessage
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.ExternalAnnotator
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.progress.runBlockingCancellable
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileContentChangeEvent
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Asks Tazel what is wrong with one of its text files. */
object TazelTextCheck {
    /** By file name, Tazel's command that checks the file. It has none for the two files of the Ferme. */
    private val COMMANDS = mapOf(
        "tazel_options.txt" to listOf("options", "validate", "--local"),
        "tazel_custom.txt" to listOf("custom-cmds", "validate", "--local"),
        "tazel_envs.txt" to listOf("envs", "validate", "--local"),
        // There is no validate for registries; this reads the file that holds here and reports its first mistake.
        "tazel_registries.txt" to listOf("log", "registries"),
        ".tazelignore" to listOf("ignore", "validate"),
    )

    private val TIMEOUT = 20.seconds

    /** The most problems kept of one run; Tazel stops at its first. */
    private const val MAX_PROBLEMS = 100

    /** The longest message, help and code kept: they quote the file, which a project chose. */
    private const val MAX_TEXT = 1000

    fun commandFor(fileName: String): List<String>? = COMMANDS[fileName]

    /**
     * The problems Tazel finds at places of [file], reading it from the disk in its directory; problems of other files
     * (an included one, another `.tazelignore`) are left out. Empty when the file has no check, the project is not
     * trusted, there is no usable `tazel`, or it takes longer than [timeout]. It runs nothing of the module.
     */
    suspend fun problems(project: Project, file: Path, timeout: Duration = TIMEOUT): List<TazelMessage.Diagnostic> {
        val command = commandFor(file.fileName.toString()) ?: return emptyList()
        val directory = file.parent ?: return emptyList()
        // --nooptions: a mistake in a tazel_options.txt must not stand in the way of checking another file, and in
        // TAZEL_HOME/User the user's own file would count as a project's.
        val invocation = TazelInvocation(command, extraArguments = listOf("--nooptions"))
        val found = ArrayList<TazelMessage.Diagnostic>()
        try {
            withTimeoutOrNull(timeout) {
                TazelCli.getInstance().run(project, invocation, directory, keepMessages = false) {
                    if (it is TazelMessage.Diagnostic && found.size < MAX_PROBLEMS) found.add(bounded(it))
                }
            } ?: thisLogger().info("tazel ${command.joinToString(" ")} did not end within $timeout")
        } catch (error: CancellationException) {
            throw error
        } catch (error: TazelUntrustedException) {
            thisLogger().debug(error)
        } catch (error: TazelUnavailableException) {
            thisLogger().debug(error)
        } catch (error: IOException) {
            thisLogger().info(error)
        } catch (error: IllegalStateException) {
            // Tazel printed a line longer than the plugin reads.
            thisLogger().info(error)
        }
        return found.filter { isAt(directory, it.file, file) }
    }

    private fun bounded(problem: TazelMessage.Diagnostic): TazelMessage.Diagnostic {
        fun short(text: String) = StringUtil.shortenTextWithEllipsis(text, MAX_TEXT, 0)
        return problem.copy(
            message = short(problem.message),
            help = problem.help?.let(::short),
            code = problem.code?.let(::short),
            label = null,
        )
    }

    // Tazel names a file below its directory from there, and any other in full.
    private fun isAt(directory: Path, named: String?, file: Path): Boolean {
        val path = named?.let { TazelModuleRoot.fileAt(directory, it) } ?: return false
        return try {
            Files.isSameFile(path, file)
        } catch (_: IOException) {
            false
        }
    }
}

/**
 * Marks what [TazelTextCheck] finds. Tazel reads the disk, so a file with unsaved changes is not marked: its places
 * would not be those of the editor. [TazelTextSaveListener] has the file checked again when it is saved.
 */
class TazelValidateAnnotator :
    ExternalAnnotator<TazelValidateAnnotator.Request, List<TazelMessage.Diagnostic>>(),
    DumbAware {
    class Request(val project: Project, val file: Path)

    override fun collectInformation(file: PsiFile): Request? {
        val virtualFile = file.virtualFile ?: return null
        if (!virtualFile.isInLocalFileSystem || TazelTextCheck.commandFor(virtualFile.name) == null) return null
        val documents = FileDocumentManager.getInstance()
        val document = documents.getDocument(virtualFile) ?: return null
        if (documents.isDocumentUnsaved(document)) return null
        return Request(file.project, virtualFile.toNioPath())
    }

    // Outside any read action; the IDE cancels it through its progress indicator, which ends the process.
    override fun doAnnotate(collectedInfo: Request): List<TazelMessage.Diagnostic> =
        runBlockingCancellable { TazelTextCheck.problems(collectedInfo.project, collectedInfo.file) }

    override fun apply(file: PsiFile, annotationResult: List<TazelMessage.Diagnostic>, holder: AnnotationHolder) {
        val document = file.viewProvider.document ?: return
        for (problem in annotationResult) {
            val line = problem.line?.minus(1) ?: continue
            if (line !in 0..<document.lineCount) continue
            val lineStart = document.getLineStartOffset(line)
            val lineEnd = document.getLineEndOffset(line)
            // Tazel counts columns in UTF-16 units from 1, as the document does from 0.
            val column = (problem.column ?: 1).coerceIn(1, lineEnd - lineStart + 1)
            val start = lineStart + column - 1
            val end = start + (problem.width ?: 1).coerceAtLeast(1).coerceAtMost(lineEnd - start)

            val message = problem.message + problem.code?.let { " ($it)" }.orEmpty()
            val help = problem.help?.let { TazelBundle.message("annotation.help", it) }
            val tooltip = listOfNotNull(message, help).joinToString("<br>") { StringUtil.escapeXmlEntities(it) }
            val annotation = holder.newAnnotation(HighlightSeverity.ERROR, message)
                .tooltip("<html>$tooltip</html>")
                .range(TextRange(start, end))
            // Something is missing at the end of the line.
            if (start == end) annotation.afterEndOfLine().create() else annotation.create()
        }
    }
}

/** `validate` reads the disk, so a text file is checked again when it is saved; saving alone restarts nothing. */
class TazelTextSaveListener(private val project: Project) : BulkFileListener {
    override fun after(events: List<VFileEvent>) {
        for (event in events) {
            if (event !is VFileContentChangeEvent || !event.isFromSave) continue
            if (TazelTextCheck.commandFor(event.file.name) == null) continue
            val document = FileDocumentManager.getInstance().getCachedDocument(event.file) ?: continue
            val file = PsiDocumentManager.getInstance(project).getCachedPsiFile(document) ?: continue
            DaemonCodeAnalyzer.getInstance(project).restart(file, "Tazel text file saved")
        }
    }
}
