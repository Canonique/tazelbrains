// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.model

import co.canonique.tazelbrains.TazelPlatformTestCase
import co.canonique.tazelbrains.TazelProjectFileListener
import co.canonique.tazelbrains.TazelStartupActivity
import co.canonique.tazelbrains.TazelTrustListener
import co.canonique.tazelbrains.settings.ProjectFileChangeAction
import co.canonique.tazelbrains.settings.TazelApplicationSettings
import co.canonique.tazelbrains.settings.TazelProjectSettings
import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.application.runWriteAction
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.vfs.newvfs.events.VFileContentChangeEvent
import com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent
import kotlinx.coroutines.runBlocking
import java.nio.file.Files

class TazelSyncTest : TazelPlatformTestCase() {
    private val sync get() = TazelSyncService.getInstance(project)

    private fun syncAndWait(): SyncState {
        val job = sync.requestSync("test")
        waitFor("sync did not finish") { job.isCompleted }
        return sync.state.value
    }

    fun testReadsTheTargetsAndTheCompilationDatabase() {
        writeModule()

        val state = syncAndWait() as SyncState.Synced

        assertNull(state.warning)
        assertEquals(
            listOf("//:hello", "//:hello_test", "//lib:util"),
            state.workspace.targets.map { it.label.toString() },
        )
        assertEquals(listOf("main.c"), state.workspace.compileCommands.map { it.file })
        assertTrue(file(".tazel/ide/compile_commands.json").isFile)
        assertEquals(state.workspace, sync.workspace)
        assertTrue(sync.moduleFound)
        assertEquals(
            "--message-format=jsonl query --output streamed-jsonproto //...",
            fake.calls().first(),
        )
    }

    fun testSaysThatThereIsNoModule() {
        assertEquals(SyncState.NotAModule, syncAndWait())
        assertEmpty(fake.calls(withVersion = true))
        assertFalse(sync.moduleFound)
    }

    fun testRunsNothingInAnUntrustedProject() {
        writeModule()
        distrust()

        assertEquals(SyncState.Untrusted, syncAndWait())
        assertEmpty(fake.calls(withVersion = true))

        TrustedProjects.setProjectTrusted(project, true)
        TazelTrustListener().onProjectTrusted(project)
        waitFor("trusting did not sync") { sync.state.value is SyncState.Synced }
    }

    fun testKeepsTheLastModelWhenSyncFails() {
        writeModule()
        val good = syncAndWait().current
        fake.answer("query", """{"kind":"error","code":"E0500","message":"BUILD.csx:2: broken"}""", exit = 1)

        val state = syncAndWait() as SyncState.Failed

        assertEquals("tazel query: error[E0500]: BUILD.csx:2: broken", state.message)
        assertEquals(good, state.previous)
    }

    fun testWarnsWhenTheDatabaseCannotBeWritten() {
        writeModule()
        fake.script("ide", "")
        fake.answer("ide", """{"kind":"error","code":"E0500","message":"no compiler"}""", exit = 1)

        val state = syncAndWait() as SyncState.Synced

        assertEquals("tazel ide compdb: error[E0500]: no compiler", state.warning)
        assertNull(state.workspace.compilationDatabase)
        assertEquals(3, state.workspace.targets.size)
    }

    fun testRefusesAnOldTazel() {
        writeModule()
        fake.version("0.7.0")
        // The version is asked once per file: a touched file is asked again.
        fake.path.toFile().setLastModified(1_000_000_000_000)

        val state = syncAndWait() as SyncState.Failed

        assertTrue(state.message, "0.7.0" in state.message && "0.8.0" in state.message)
        assertEmpty(fake.calls())
    }

    fun testSaysThatTazelIsMissing() {
        writeModule()
        TazelApplicationSettings.getInstance().state.tazelPath = "/nowhere/tazel"

        val state = syncAndWait() as SyncState.Failed

        assertTrue(state.message, "/nowhere/tazel" in state.message)
    }

    fun testSaysThatAVersionCannotBeRead() {
        writeModule()
        fake.answer("version", "nonsense")
        fake.path.toFile().setLastModified(1_100_000_000_000)

        assertTrue(syncAndWait() is SyncState.Failed)
    }

    fun testANewRequestCancelsTheRunningSync() {
        writeModule()
        fake.script("query", "[ -f \"\$dir/fast\" ] || { touch \"\$dir/fast\"; sleep 30; }")
        val first = sync.requestSync("first")
        waitFor("query did not start") { fake.calls().isNotEmpty() }

        val second = sync.requestSync("second")

        waitFor("sync did not finish") { second.isCompleted }
        assertTrue(first.isCancelled)
        assertTrue(sync.state.value is SyncState.Synced)
    }

    fun testReportsStateChanges() {
        writeModule()
        val seen = ArrayList<SyncState>()
        val parent = Disposer.newDisposable(testRootDisposable, "observer")
        sync.observe(parent) { seen += it }

        syncAndWait()
        waitFor("the last state was not seen") { seen.lastOrNull() is SyncState.Synced }

        assertTrue(seen.first() == SyncState.NotSynced || seen.first() is SyncState.Syncing)
    }

    fun testSyncsOnOpenUnlessToldNot() {
        writeModule()
        TazelProjectSettings.getInstance(project).state.syncOnOpen = false
        runBlocking { TazelStartupActivity().execute(project) }
        assertEmpty(fake.calls(withVersion = true))

        TazelProjectSettings.getInstance(project).state.syncOnOpen = true
        runBlocking { TazelStartupActivity().execute(project) }
        waitFor("opening did not sync") { sync.state.value is SyncState.Synced }
    }

    fun testStartingUpWithoutAModuleDoesNothing() {
        runBlocking { TazelStartupActivity().execute(project) }
        assertEquals(SyncState.NotSynced, sync.state.value)
    }

    fun testTrustingAProjectThatWasNotWaitingDoesNothing() {
        writeModule()
        TazelTrustListener().onProjectTrusted(project)
        assertEquals(SyncState.NotSynced, sync.state.value)
    }

    fun testSyncsAtOnceWhenProjectFilesChangeAndThatIsSet() {
        writeModule()
        TazelProjectSettings.getInstance(project).state.onProjectFileChange = ProjectFileChangeAction.SYNC

        write("BUILD.csx", "// changed\n")
        sync.projectFilesChanged()

        waitFor("the change did not sync") { sync.state.value is SyncState.Synced }
    }

    fun testOnlyOffersToSyncByDefaultAndCanDoNothing() {
        writeModule()
        sync.projectFilesChanged()
        waitFor("the module was not looked for") { sync.moduleFound }
        sync.projectFilesChanged()
        TazelProjectSettings.getInstance(project).state.onProjectFileChange = ProjectFileChangeAction.NOTHING
        sync.projectFilesChanged()

        assertEquals(SyncState.NotSynced, sync.state.value)
        assertEmpty(fake.calls(withVersion = true))
    }

    fun testTheListenerConcernsProjectFilesOfTheProjectOnly() {
        val listener = TazelProjectFileListener(project)
        fun changed(file: VirtualFile) = VFileContentChangeEvent(this, file, 0, 1)

        assertTrue(listener.concerns(changed(write("a/BUILD.csx"))))
        assertTrue(listener.concerns(changed(write("MODULE.csx"))))
        assertFalse(listener.concerns(changed(write("other.csx"))))
        assertFalse(listener.concerns(changed(write(".tazel/x/BUILD.csx"))))
        val renamed = write("renamed.txt")
        val rename = VFilePropertyChangeEvent(this, renamed, VirtualFile.PROP_NAME, "BUILD.csx", "renamed.txt")
        assertTrue(listener.concerns(rename))

        val outsideDirectory = Files.createDirectories(moduleRoot.resolveSibling("${moduleRoot.fileName}-outside"))
        val outside = outsideDirectory.resolve("BUILD.csx")
        Files.writeString(outside, "")
        val outsideFile = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(outside)!!
        assertFalse(listener.concerns(changed(outsideFile)))
        outsideDirectory.toFile().deleteRecursively()
    }

    fun testASavedProjectFileReachesTheListener() {
        writeModule()
        TazelProjectSettings.getInstance(project).state.onProjectFileChange = ProjectFileChangeAction.SYNC

        val event = VFileContentChangeEvent(this, write("BUILD.csx"), 0, 1)
        runWriteAction { project.messageBus.syncPublisher(VirtualFileManager.VFS_CHANGES).after(listOf(event)) }

        waitFor("the change did not sync") { sync.state.value is SyncState.Synced }
    }
}
