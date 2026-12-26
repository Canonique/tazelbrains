// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.settings

import com.intellij.openapi.components.BaseState
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.SimplePersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.StoragePathMacros
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project

/** How the plugin treats Tazel's .NET daemon (CLI.md, `TAZEL_DAEMON`). */
enum class DaemonMode(val environmentValue: String) {
    /** Use a daemon that runs; start none (Tazel's default). */
    AUTO("auto"),

    /** Start a daemon when none runs, so the next commands answer at IDE speed. */
    START("start"),

    /** Never use a daemon. */
    OFF("off"),
}

/** Where sync writes the compilation database. */
enum class CompilationDatabaseLocation {
    /** `.tazel/ide/compile_commands.json`: nothing is written into the source tree (the default). */
    TAZEL_DIRECTORY,

    /** `compile_commands.json` at the module root, where CLion and clangd look for it, as `tazel ide compdb` does. */
    MODULE_ROOT,
}

/** Settings of this IDE installation: which programs to run. */
@Service(Service.Level.APP)
@State(name = "TazelApplicationSettings", storages = [Storage("tazel.xml")])
class TazelApplicationSettings : SimplePersistentStateComponent<TazelApplicationSettings.State>(State()) {
    class State : BaseState() {
        /** The `tazel` executable; empty means: search PATH, then the usual install places. */
        var tazelPath by string("")

        /** The C# language server executable; empty means: the downloaded copy, then PATH. */
        var languageServerPath by string("")

        /** Extra arguments for the language server, one per line. */
        var languageServerArguments by string("")

        /** Whether MODULE.csx / BUILD.csx get C# support through the language server. */
        var languageServerEnabled by property(true)

        /** How Tazel's daemon is used for commands the plugin runs. */
        var daemonMode by enum(DaemonMode.AUTO)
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
        /** The module root relative to the project directory; empty means the project directory itself. */
        var moduleRoot by string("")

        /** Sync when the project opens. */
        var syncOnOpen by property(true)

        /** Sync again after a MODULE.csx or BUILD.csx is saved. */
        var syncOnProjectFileChange by property(true)

        /** Where sync writes compile_commands.json. */
        var compilationDatabaseLocation by enum(CompilationDatabaseLocation.TAZEL_DIRECTORY)

        /** `--mode` for sync and new run configurations: `debug` or `release`; empty leaves Tazel's default. */
        var mode by string("")

        /** `--platform` for sync and new run configurations; empty leaves Tazel's default. */
        var platform by string("")
    }

    companion object {
        fun getInstance(project: Project): TazelProjectSettings = project.service()
    }
}
