// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.run

import co.canonique.tazelbrains.editor.TazelDeclarations
import co.canonique.tazelbrains.model.TazelSyncService
import com.intellij.execution.Executor
import com.intellij.execution.Location
import com.intellij.execution.PsiLocation
import com.intellij.execution.configurations.RunConfiguration
import com.intellij.execution.testframework.sm.runner.SMTRunnerConsoleProperties
import com.intellij.execution.testframework.sm.runner.SMTestLocator
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.psi.search.GlobalSearchScope

/** The test view of `tazel test` and `tazel coverage`. */
class TazelTestConsoleProperties(configuration: RunConfiguration, executor: Executor) :
    SMTRunnerConsoleProperties(configuration, FRAMEWORK, executor) {

    init {
        isIdBasedTestTree = true
    }

    override fun getTestLocator(): SMTestLocator = TazelTestLocator

    companion object {
        const val FRAMEWORK = "Tazel"
    }
}

/** Leads from a test in the test view to its declaration, by the targets of the last sync. */
object TazelTestLocator : SMTestLocator, DumbAware {
    const val PROTOCOL = "tazel"

    override fun getLocation(
        protocol: String,
        path: String,
        project: Project,
        scope: GlobalSearchScope,
    ): List<Location<PsiElement>> {
        if (protocol != PROTOCOL) return emptyList()
        val workspace = TazelSyncService.getInstance(project).workspace ?: return emptyList()
        val target = workspace.target(path) ?: return emptyList()
        val element = TazelDeclarations.find(project, workspace.moduleRoot, target) ?: return emptyList()
        return listOf(PsiLocation.fromPsiElement(element))
    }
}
