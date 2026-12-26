// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains

import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import kotlinx.coroutines.CoroutineScope

/** The coroutine scope of the plugin in one project: cancelled when the project closes or the plugin unloads. */
@Service(Service.Level.PROJECT)
class TazelProjectScope(val scope: CoroutineScope) {
    companion object {
        fun getInstance(project: Project): TazelProjectScope = project.service()
    }
}
