// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.model

import com.intellij.build.DefaultBuildDescriptor
import com.intellij.build.SyncViewManager
import com.intellij.build.events.MessageEvent
import com.intellij.build.events.impl.FailureResultImpl
import com.intellij.build.events.impl.FileMessageEventImpl
import com.intellij.build.events.impl.FinishBuildEventImpl
import com.intellij.build.events.impl.MessageEventImpl
import com.intellij.build.events.impl.OutputBuildEventImpl
import com.intellij.build.events.impl.StartBuildEventImpl
import com.intellij.build.events.impl.SuccessResultImpl
import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.util.messages.Topic
import co.canonique.tazelbrains.cli.TazelCli
import co.canonique.tazelbrains.cli.TazelNotFoundException
import co.canonique.tazelbrains.protocol.Problem
import co.canonique.tazelbrains.protocol.Severity
import co.canonique.tazelbrains.protocol.TazelMessage
import co.canonique.tazelbrains.protocol.MessageRenderer
import co.canonique.tazelbrains.settings.TazelProjectSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.nio.file.Path

/** Hears of every change of [SyncState]. */
fun interface TazelSyncListener {
    fun stateChanged(state: SyncState)

    companion object {
        @JvmField
        @Topic.ProjectLevel
        val TOPIC: Topic<TazelSyncListener> = Topic(TazelSyncListener::class.java, Topic.BroadcastDirection.NONE)
    }
}

/**
 * Keeps the [TazelWorkspace] of the project: runs sync on request, one at a time (a new request cancels the one
 * running), shows it in the Sync tool window, and tells [TazelSyncListener]s.
 *
 * Sync runs Tazel, and Tazel runs the project's `MODULE.csx` and `BUILD.csx` (C# scripts), so nothing runs in a
 * project the user has not trusted.
 */
@Service(Service.Level.PROJECT)
class TazelSyncService(private val project: Project, private val scope: CoroutineScope) : Disposable {
    private val stateFlow = MutableStateFlow(initialState())
    private var running: Job? = null

    /** What the last learned about `tazel ide workspace` (null: not asked yet). Reset when the executable changes. */
    @Volatile
    private var ideWorkspaceSupported: Boolean? = null

    /** The current state. */
    val state: StateFlow<SyncState> get() = stateFlow.asStateFlow()

    /** The last good model, if any. */
    val workspace: TazelWorkspace? get() = stateFlow.value.current

    /**
     * Starts a sync; a sync that runs is cancelled first. [delayMillis] lets saves of several project files end in
     * one sync. Returns the job, so callers (and tests) can wait for it.
     */
    fun requestSync(reason: String, delayMillis: Long = 0): Job? {
        val root = TazelModuleRoot.find(project)
        if (root == null) {
            setState(SyncState.NotAModule)
            return null
        }
        if (!isTrusted()) {
            setState(SyncState.Untrusted)
            return null
        }

        synchronized(this) {
            running?.cancel()
            val job = scope.launch {
                if (delayMillis > 0) delay(delayMillis)
                sync(root, reason)
            }
            running = job
            return job
        }
    }

    /** Forgets what was learned about the executable; called when the settings change. */
    fun executableChanged() {
        ideWorkspaceSupported = null
    }

    private suspend fun sync(root: Path, reason: String) {
        val previous = stateFlow.value.current
        setState(SyncState.Syncing(previous))
        val settings = TazelProjectSettings.getInstance(project).state
        val database = TazelModuleRoot.compilationDatabase(root, settings.compilationDatabaseLocation)
        val view = SyncView(project, root, reason)
        view.start()

        val cli = TazelCli.getInstance()
        val loader = WorkspaceLoader(run = { invocation ->
            view.output("> tazel ${invocation.toArguments().joinToString(" ")}\n")
            cli.run(invocation, root) { message -> view.message(message) }
        })

        val result = try {
            loader.load(
                moduleRoot = root,
                compilationDatabase = database,
                mode = settings.mode?.takeIf { it.isNotBlank() },
                platform = settings.platform?.takeIf { it.isNotBlank() },
                ideWorkspaceSupported = ideWorkspaceSupported,
            )
        } catch (error: TazelNotFoundException) {
            LoadResult.Failed(error.message ?: "tazel was not found", emptyList(), null)
        } catch (error: java.io.IOException) {
            LoadResult.Failed("sync failed: ${error.message}", emptyList(), ideWorkspaceSupported)
        } catch (error: IllegalStateException) {
            LoadResult.Failed("sync failed: ${error.message}", emptyList(), ideWorkspaceSupported)
        }

        when (result) {
            is LoadResult.Loaded -> {
                ideWorkspaceSupported = result.ideWorkspaceSupported
                LocalFileSystem.getInstance().refreshNioFiles(listOf(database))
                view.finish(null, "${result.workspace.targets.size} targets, ${result.workspace.compileCommands.size} compile commands")
                setState(SyncState.Synced(result.workspace))
            }
            is LoadResult.Failed -> {
                ideWorkspaceSupported = result.ideWorkspaceSupported ?: ideWorkspaceSupported
                view.finish(result, result.message)
                setState(SyncState.Failed(result.message, result.problems, previous))
                notifyFailure(result.message)
            }
        }
    }

    private fun isTrusted(): Boolean = TrustedProjects.isProjectTrusted(project)

    private fun initialState(): SyncState = SyncState.NotSynced

    private fun setState(state: SyncState) {
        stateFlow.value = state
        if (project.isDisposed) return
        ApplicationManager.getApplication().invokeLater({
            if (!project.isDisposed) project.messageBus.syncPublisher(TazelSyncListener.TOPIC).stateChanged(state)
        }, project.disposed)
    }

    private fun notifyFailure(message: String) {
        NotificationGroupManager.getInstance()
            .getNotificationGroup("Tazel")
            .createNotification("Tazel sync failed", message, NotificationType.ERROR)
            .notify(project)
    }

    override fun dispose() {
        running?.cancel()
    }

    companion object {
        fun getInstance(project: Project): TazelSyncService = project.service()
    }
}

/** One sync, shown in the Sync tool window, with Tazel's messages and the problems they name. */
private class SyncView(private val project: Project, private val root: Path, private val reason: String) {
    private val id = Any()
    private val manager get() = project.service<SyncViewManager>()

    fun start() {
        val descriptor = DefaultBuildDescriptor(id, "Tazel sync", root.toString(), System.currentTimeMillis())
        manager.onEvent(id, StartBuildEventImpl(descriptor, "Syncing the Tazel module ($reason)"))
    }

    fun output(text: String) {
        manager.onEvent(id, OutputBuildEventImpl(id, text, true))
    }

    fun message(message: TazelMessage) {
        // Query and compdb output is data, not something to read: only messages for people are shown.
        if (message is TazelMessage.Output || message is TazelMessage.Text) return
        output(MessageRenderer.render(message))
    }

    fun finish(failure: LoadResult.Failed?, summary: String) {
        failure?.problems?.forEach(::problem)
        if (failure != null && failure.problems.isEmpty()) {
            manager.onEvent(id, MessageEventImpl(id, MessageEvent.Kind.ERROR, "Tazel", failure.message, failure.message))
        }
        val result = if (failure == null) SuccessResultImpl() else FailureResultImpl(failure.message)
        manager.onEvent(id, FinishBuildEventImpl(id, null, System.currentTimeMillis(), summary, result))
    }

    private fun problem(problem: Problem) {
        val file = root.resolve(problem.file).toFile()
        val kind = when (problem.severity) {
            Severity.ERROR -> MessageEvent.Kind.ERROR
            Severity.WARNING -> MessageEvent.Kind.WARNING
            Severity.INFO -> MessageEvent.Kind.INFO
        }
        val title = (problem.code?.let { "$it: " } ?: "") + problem.message
        manager.onEvent(
            id,
            FileMessageEventImpl(
                id,
                kind,
                "Tazel",
                title,
                title,
                com.intellij.build.FilePosition(file, problem.line - 1, (problem.column ?: 1) - 1),
            ),
        )
    }

    init {
        thisLogger().debug("Tazel sync of $root: $reason")
    }
}
