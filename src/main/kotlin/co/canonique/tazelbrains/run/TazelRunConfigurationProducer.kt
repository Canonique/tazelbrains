// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.run

import co.canonique.tazelbrains.editor.TazelDeclarations
import co.canonique.tazelbrains.editor.commandFor
import com.intellij.execution.actions.ConfigurationContext
import com.intellij.execution.actions.LazyRunConfigurationProducer
import com.intellij.execution.configurations.ConfigurationFactory
import com.intellij.openapi.util.Ref
import com.intellij.psi.PsiElement

/** Makes a run configuration from a target declaration, for the gutter and the context menu. */
class TazelRunConfigurationProducer : LazyRunConfigurationProducer<TazelRunConfiguration>() {
    override fun getConfigurationFactory(): ConfigurationFactory = TazelRunConfigurationType.getInstance()

    override fun setupConfigurationFromContext(
        configuration: TazelRunConfiguration,
        context: ConfigurationContext,
        sourceElement: Ref<PsiElement>,
    ): Boolean {
        val element = context.psiLocation ?: return false
        val declared = TazelDeclarations.at(element) ?: return false
        val root = declared.moduleRoot.toNioPath()
        TazelLauncher.configure(
            configuration,
            commandFor(declared.declaration),
            declared.label.toString(),
            TazelLauncher.moduleDirectoryOption(configuration.project, root),
        )
        sourceElement.set(element)
        return true
    }

    override fun isConfigurationFromContext(
        configuration: TazelRunConfiguration,
        context: ConfigurationContext,
    ): Boolean {
        val declared = context.psiLocation?.let(TazelDeclarations::at) ?: return false
        return configuration.command == commandFor(declared.declaration) &&
            configuration.targets == listOf(declared.label.toString()) &&
            configuration.options.moduleDirectory.orEmpty() ==
            TazelLauncher.moduleDirectoryOption(configuration.project, declared.moduleRoot.toNioPath())
    }
}
