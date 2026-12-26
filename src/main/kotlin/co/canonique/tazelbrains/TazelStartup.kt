// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains

import co.canonique.tazelbrains.model.SyncState
import co.canonique.tazelbrains.model.TazelModuleRoot
import co.canonique.tazelbrains.model.TazelSyncService
import co.canonique.tazelbrains.settings.TazelProjectSettings
import com.intellij.ide.trustedProjects.TrustedProjectsListener
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent

/** Syncs a project that has a module when it opens. */
class TazelStartupActivity : ProjectActivity {
    override suspend fun execute(project: Project) {
        val sync = TazelSyncService.getInstance(project)
        if (sync.findModule() == null) return
        if (TazelProjectSettings.getInstance(project).state.syncOnOpen) {
            sync.requestSync(TazelBundle.message("sync.reason.opened"))
        }
    }
}

/** Syncs when the user trusts a project that was waiting for it. */
class TazelTrustListener : TrustedProjectsListener {
    override fun onProjectTrusted(project: Project) {
        val sync = TazelSyncService.getInstance(project)
        if (sync.state.value == SyncState.Untrusted) sync.requestSync(TazelBundle.message("sync.reason.trusted"))
    }
}

/** Tells the sync service when a `MODULE.csx` or `BUILD.csx` of the project was written, made, renamed or removed. */
class TazelProjectFileListener(private val project: Project) : BulkFileListener {
    override fun after(events: List<VFileEvent>) {
        if (events.any(::concerns)) TazelSyncService.getInstance(project).projectFilesChanged()
    }

    /** Whether [event] changes a project file of the project's module. Called on the event thread: names only. */
    internal fun concerns(event: VFileEvent): Boolean {
        val names = TazelModuleRoot.PROJECT_FILES
        val renamed = event is VFilePropertyChangeEvent && event.isRename &&
            (event.oldValue in names || event.newValue in names)
        val path = event.path
        if (!renamed && path.substringAfterLast('/') !in names) return false
        if ("/.tazel/" in path) return false
        val roots = listOfNotNull(
            project.basePath,
            TazelSyncService.getInstance(project).workspace?.moduleRoot?.toString()?.replace('\\', '/'),
        )
        return roots.any { path.startsWith("$it/") }
    }
}
