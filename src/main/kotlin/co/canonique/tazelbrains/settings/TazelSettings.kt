// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.settings

import com.intellij.openapi.components.BaseState
import com.intellij.openapi.components.RoamingType
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.SimplePersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.StoragePathMacros
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project

/** What happens when a `MODULE.csx` or `BUILD.csx` changes. */
enum class ProjectFileChangeAction { OFFER_SYNC, SYNC, NOTHING }

/** Where sync writes the compilation database. */
enum class CompilationDatabaseLocation {
    /** `.tazel/ide/compile_commands.json`: nothing is written into the source tree (the default). */
    TAZEL_DIRECTORY,

    /** `compile_commands.json` at the module root, where CLion and clangd look for it. */
    MODULE_ROOT,

    /** No compilation database. */
    NONE,
}

/** Settings of this IDE installation: which program to run. A project cannot set it. */
@Service(Service.Level.APP)
@State(name = "TazelApplicationSettings", storages = [Storage("tazel.xml", roamingType = RoamingType.DISABLED)])
class TazelApplicationSettings : SimplePersistentStateComponent<TazelApplicationSettings.State>(State()) {
    class State : BaseState() {
        /** The `tazel` executable; empty means: search PATH, then the usual install places. */
        var tazelPath by string("")
    }

    companion object {
        fun getInstance(): TazelApplicationSettings = service()
    }
}

/** Settings of one project: where its module is and when to sync. Kept in the workspace file, not shared. */
@Service(Service.Level.PROJECT)
@State(name = "TazelProjectSettings", storages = [Storage(StoragePathMacros.WORKSPACE_FILE)])
class TazelProjectSettings : SimplePersistentStateComponent<TazelProjectSettings.State>(State()) {
    class State : BaseState() {
        /** The module root relative to the project directory; empty means: the nearest `MODULE.csx`. */
        var moduleDirectory by string("")

        /** Sync when the project opens. */
        var syncOnOpen by property(true)

        /** What happens when a `MODULE.csx` or `BUILD.csx` changes. */
        var onProjectFileChange by enum(ProjectFileChangeAction.OFFER_SYNC)

        /** Arguments added to build, run and test commands, as one line. */
        var extraArguments by string("")

        /** Where sync writes compile_commands.json. */
        var compilationDatabaseLocation by enum(CompilationDatabaseLocation.TAZEL_DIRECTORY)
    }

    companion object {
        fun getInstance(project: Project): TazelProjectSettings = project.service()
    }
}
