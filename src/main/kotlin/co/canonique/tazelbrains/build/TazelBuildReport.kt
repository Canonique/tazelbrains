// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.build

import co.canonique.tazelbrains.cli.TazelInvocation
import co.canonique.tazelbrains.model.TazelModuleRoot
import co.canonique.tazelbrains.protocol.MessageRenderer
import co.canonique.tazelbrains.protocol.Problem
import co.canonique.tazelbrains.protocol.ProblemParser
import co.canonique.tazelbrains.protocol.Severity
import co.canonique.tazelbrains.protocol.TazelMessage
import com.intellij.build.BuildDescriptor
import com.intellij.build.DefaultBuildDescriptor
import com.intellij.build.FilePosition
import com.intellij.build.events.MessageEvent
import com.intellij.build.progress.BuildProgress
import com.intellij.build.progress.BuildProgressDescriptor
import com.intellij.execution.process.ProcessOutputType
import java.nio.file.Path

/**
 * One sync or build in the Sync or Build tool window: Tazel's messages as output, and the problems they name as
 * entries that lead to their file, line and column. Messages may come from any thread.
 */
class TazelBuildReport(
    private val progress: BuildProgress<BuildProgressDescriptor>,
    private val moduleRoot: Path,
    private val title: String,
) {
    private val reported = HashSet<Problem>()
    private var errors = 0

    fun start(): TazelBuildReport {
        val descriptor = DefaultBuildDescriptor(Any(), title, moduleRoot.toString(), System.currentTimeMillis())
        progress.start(
            object : BuildProgressDescriptor {
                override fun getTitle(): String = this@TazelBuildReport.title

                override fun getBuildDescriptor(): BuildDescriptor = descriptor
            },
        )
        return this
    }

    /** The command about to run. */
    fun command(invocation: TazelInvocation) {
        output("> tazel ${invocation.toArguments().joinToString(" ")}\n")
    }

    fun output(text: String, error: Boolean = false) {
        progress.output(text, if (error) ProcessOutputType.STDERR else ProcessOutputType.STDOUT)
    }

    /** Shows [message] and reports its problems. The `output` of a command is data and is not shown. */
    @Synchronized
    fun message(message: TazelMessage) {
        if (message is TazelMessage.Output) return
        val error = message is TazelMessage.Error || message is TazelMessage.ActionFailed ||
            message is TazelMessage.Diagnostic
        output(MessageRenderer.render(message), error)

        val problems = ProblemParser.fromMessage(message)
        val detail = detailOf(message)
        problems.forEach { problem(it, detail) }
        // A failed action whose output has no diagnostic (a crash, a missing program) still needs its entry.
        if (message is TazelMessage.ActionFailed && problems.none { it.severity == Severity.ERROR }) {
            errors++
            progress.message(message.description, detail ?: message.description, MessageEvent.Kind.ERROR, null)
        }
    }

    /** Reports [problem] once; [detail] is what is shown when it is selected. */
    @Synchronized
    fun problem(problem: Problem, detail: String? = null) {
        if (!reported.add(problem)) return
        val kind = when (problem.severity) {
            Severity.ERROR -> MessageEvent.Kind.ERROR
            Severity.WARNING -> MessageEvent.Kind.WARNING
            Severity.INFO -> MessageEvent.Kind.INFO
        }
        if (kind == MessageEvent.Kind.ERROR) errors++
        val text = (problem.code?.let { "$it: " } ?: "") + problem.message
        val file = TazelModuleRoot.fileAt(moduleRoot, problem.file)
        if (file == null) {
            progress.message(text, detail ?: text, kind, null)
        } else {
            val position = FilePosition(file, problem.line - 1, (problem.column ?: 1) - 1)
            progress.fileMessage(text, detail ?: text, kind, position)
        }
    }

    /** A warning of the plugin's own, without a place. */
    fun warning(text: String) {
        progress.message(text, text, MessageEvent.Kind.WARNING, null)
    }

    fun succeed() {
        progress.finish()
    }

    /** Fails; [reason] becomes an entry when no message named a problem. */
    @Synchronized
    fun fail(reason: String) {
        if (errors == 0) {
            errors++
            progress.message(reason, reason, MessageEvent.Kind.ERROR, null)
        }
        progress.fail()
    }

    fun cancel() {
        progress.cancel()
    }

    private fun detailOf(message: TazelMessage): String? = when (message) {
        is TazelMessage.ActionFailed, is TazelMessage.Action, is TazelMessage.Error, is TazelMessage.Diagnostic ->
            MessageRenderer.render(message).take(MAX_DETAIL_CHARS)

        else -> null
    }

    private companion object {
        const val MAX_DETAIL_CHARS = 64 * 1024
    }
}
