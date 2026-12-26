// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.editor

import co.canonique.tazelbrains.TazelBundle
import co.canonique.tazelbrains.cli.TazelCommand
import co.canonique.tazelbrains.lang.TargetDeclaration
import com.intellij.execution.lineMarker.ExecutorAction
import com.intellij.execution.lineMarker.RunLineMarkerContributor
import com.intellij.icons.AllIcons
import com.intellij.openapi.project.DumbAware
import com.intellij.psi.PsiElement

/** What the gutter and the context menu do with a declaration: test tests, run programs, build the rest. */
fun commandFor(declaration: TargetDeclaration): TazelCommand = when {
    declaration.isTest -> TazelCommand.TEST
    declaration.isExecutable -> TazelCommand.RUN
    else -> TazelCommand.BUILD
}

/** The gutter icon beside the name of a target declaration in `BUILD.csx`. */
class TazelRunLineMarkerContributor :
    RunLineMarkerContributor(),
    DumbAware {
    override fun getInfo(element: PsiElement): Info? {
        val declared = TazelDeclarations.at(element) ?: return null
        val command = commandFor(declared.declaration)
        val icon = if (command == TazelCommand.TEST) {
            AllIcons.RunConfigurations.TestState.Run
        } else {
            AllIcons.RunConfigurations.TestState.Run_run
        }
        return Info(icon, ExecutorAction.getActions(0)) {
            TazelBundle.message("gutter.tooltip", command.word, declared.label.toString())
        }
    }
}
