// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.run

import co.canonique.tazelbrains.TazelBundle
import co.canonique.tazelbrains.TazelIcons
import com.intellij.execution.configurations.ConfigurationTypeUtil
import com.intellij.execution.configurations.RunConfiguration
import com.intellij.execution.configurations.SimpleConfigurationType
import com.intellij.openapi.components.BaseState
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.NotNullLazyValue

/** The "Tazel" run configuration type: build, test, run or coverage of labels. */
class TazelRunConfigurationType :
    SimpleConfigurationType(
        ID,
        TazelBundle.message("run.configuration.name"),
        TazelBundle.message("run.configuration.description"),
        NotNullLazyValue.createValue { TazelIcons.Tazel },
    ) {
    override fun createTemplateConfiguration(project: Project): RunConfiguration =
        TazelRunConfiguration(project, this, TazelBundle.message("run.configuration.name"))

    override fun getOptionsClass(): Class<out BaseState> = TazelRunConfigurationOptions::class.java

    companion object {
        const val ID = "TazelRunConfiguration"

        fun getInstance(): TazelRunConfigurationType =
            ConfigurationTypeUtil.findConfigurationType(TazelRunConfigurationType::class.java)
    }
}
