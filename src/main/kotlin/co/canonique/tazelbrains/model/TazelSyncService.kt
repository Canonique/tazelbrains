// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.model

import co.canonique.tazelbrains.TazelBundle
import co.canonique.tazelbrains.TazelNotifications
import co.canonique.tazelbrains.TazelTrust
import co.canonique.tazelbrains.TazelUntrustedException
import co.canonique.tazelbrains.build.TazelBuildReport
import co.canonique.tazelbrains.cli.TazelCli
import co.canonique.tazelbrains.cli.TazelInvocation
import co.canonique.tazelbrains.cli.TazelUnavailableException
import co.canonique.tazelbrains.settings.ProjectFileChangeAction
import co.canonique.tazelbrains.settings.TazelProjectSettings
import com.intellij.build.SyncViewManager
import com.intellij.notification.Notification
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.EDT
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.asContextElement
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.platform.ide.progress.withBackgroundProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.file.Path

/**
 * Keeps the [TazelWorkspace] of the project: runs sync on request, one at a time (a new request cancels the one
 * running), and shows it in the Sync tool window.
 *
 * Sync runs Tazel, and Tazel runs the project's `MODULE.csx` and `BUILD.csx` (C# scripts), so nothing runs in a
 * project the user has not trusted.
 */
@Service(Service.Level.PROJECT)
class TazelSyncService(private val project: Project, private val scope: CoroutineScope) {
    private val stateFlow = MutableStateFlow<SyncState>(SyncState.NotSynced)
    private var running: Job? = null
    private var offer: Notification? = null

    /** Whether a module was found, so the tool window has something to show. */
    @Volatile
    var moduleFound: Boolean = false
        private set

    /** The current state. */
    val state: StateFlow<SyncState> get() = stateFlow.asStateFlow()

    /** The last good model, if any. */
    val workspace: TazelWorkspace? get() = stateFlow.value.current

    /** Calls [onState] on the event thread with the state now and at every change, until [parent] is disposed. */
    fun observe(parent: Disposable, onState: (SyncState) -> Unit) {
        val job = scope.launch(Dispatchers.EDT + ModalityState.any().asContextElement()) {
            state.collect { onState(it) }
        }
        Disposer.register(parent) { job.cancel() }
    }

    /**
     * Starts a sync; a sync that runs is cancelled first. [delayMillis] lets saves of several project files end in
     * one sync. Returns the job, so callers (and tests) can wait for it.
     */
    @Synchronized
    fun requestSync(reason: String, delayMillis: Long = 0): Job {
        val previous = running
        previous?.cancel()
        offer?.expire()
        val job = scope.launch {
            previous?.join()
            delay(delayMillis)
            sync(reason)
        }
        running = job
        return job
    }

    /** Looks for the module again and lets the tool window appear when there is one. */
    suspend fun findModule(): Path? {
        val root = withContext(Dispatchers.IO) { TazelModuleRoot.find(project) }
        moduleFound = root != null
        if (root != null) {
            ToolWindowManager.getInstance(project).invokeLater {
                ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID)?.isAvailable = true
            }
        }
        return root
    }

    /** What the settings say happens when a `MODULE.csx` or `BUILD.csx` changed. */
    fun projectFilesChanged() {
        when (TazelProjectSettings.getInstance(project).state.onProjectFileChange) {
            ProjectFileChangeAction.SYNC -> requestSync(TazelBundle.message("sync.reason.changed"), CHANGE_DELAY_MILLIS)
            ProjectFileChangeAction.OFFER_SYNC -> scope.launch { offerSync() }
            ProjectFileChangeAction.NOTHING -> Unit
        }
    }

    private suspend fun offerSync() {
        if (findModule() == null) return
        synchronized(this) {
            if (offer?.isExpired == false) return
            offer = TazelNotifications.offerSync(project) { requestSync(TazelBundle.message("sync.reason.changed")) }
        }
    }

    private suspend fun sync(reason: String) {
        val root = findModule()
        if (root == null) {
            stateFlow.value = SyncState.NotAModule
            return
        }
        if (!TazelTrust.isTrusted(project, root)) {
            stateFlow.value = SyncState.Untrusted
            return
        }

        val previous = stateFlow.value.current
        stateFlow.value = SyncState.Syncing(previous)
        val report = TazelBuildReport(
            SyncViewManager.createBuildProgress(project),
            root,
            TazelBundle.message("sync.title", reason),
        ).start()
        try {
            val result = withBackgroundProgress(project, TazelBundle.message("sync.progress"), true) {
                load(root, report)
            }
            stateFlow.value = apply(result, report, previous)
        } catch (error: CancellationException) {
            report.cancel()
            stateFlow.value = previous?.let { SyncState.Synced(it) } ?: SyncState.NotSynced
            throw error
        } catch (error: TazelUnavailableException) {
            stateFlow.value = failed(error.message.orEmpty(), report, previous)
            TazelNotifications.tazelUnavailable(project, error.message.orEmpty())
        } catch (error: TazelUntrustedException) {
            report.fail(error.message.orEmpty())
            stateFlow.value = SyncState.Untrusted
        } catch (error: IOException) {
            stateFlow.value = failed(error.toString(), report, previous)
            TazelNotifications.syncFailed(project, error.toString())
        } catch (error: IllegalStateException) {
            stateFlow.value = failed(error.message.orEmpty(), report, previous)
            TazelNotifications.syncFailed(project, error.message.orEmpty())
        }
    }

    private suspend fun load(root: Path, report: TazelBuildReport): LoadResult {
        val location = TazelProjectSettings.getInstance(project).state.compilationDatabaseLocation
        val database = TazelModuleRoot.compilationDatabase(root, location)
        val cli = TazelCli.getInstance()
        val loader = WorkspaceLoader(run = { invocation: TazelInvocation ->
            report.command(invocation)
            cli.run(project, invocation, root, onStderr = {
                report.output(it, error = true)
            }, onMessage = report::message)
        })
        return loader.load(root, database)
    }

    private fun apply(result: LoadResult, report: TazelBuildReport, previous: TazelWorkspace?): SyncState =
        when (result) {
            is LoadResult.Loaded -> {
                result.workspace.compilationDatabase?.let { LocalFileSystem.getInstance().refreshNioFiles(listOf(it)) }
                report.output(TazelBundle.message("sync.summary", result.workspace.targets.size) + "\n")
                val warning = result.warning
                if (warning != null) {
                    warning.problems.forEach { report.problem(it) }
                    report.warning(warning.message)
                }
                report.succeed()
                SyncState.Synced(result.workspace, warning?.message)
            }

            is LoadResult.Failed -> {
                result.failure.problems.forEach { report.problem(it) }
                TazelNotifications.syncFailed(project, result.failure.message)
                failed(result.failure.message, report, previous)
            }
        }

    private fun failed(message: String, report: TazelBuildReport, previous: TazelWorkspace?): SyncState {
        report.fail(message)
        return SyncState.Failed(message, previous)
    }

    companion object {
        const val TOOL_WINDOW_ID = "Tazel"

        /** How long sync waits after a project file changed, for further changes. */
        private const val CHANGE_DELAY_MILLIS = 500L

        fun getInstance(project: Project): TazelSyncService = project.service()
    }
}
