// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.build

import co.canonique.tazelbrains.TazelPlatformTestCase
import co.canonique.tazelbrains.cli.TazelCommand
import co.canonique.tazelbrains.model.TazelSyncService
import co.canonique.tazelbrains.run.TazelLauncher
import com.intellij.build.BuildProgressListener
import com.intellij.build.BuildViewManager
import com.intellij.build.SyncViewManager
import com.intellij.build.events.BuildEvent
import com.intellij.build.events.FailureResult
import com.intellij.build.events.FileMessageEvent
import com.intellij.build.events.FinishBuildEvent
import com.intellij.build.events.MessageEvent
import com.intellij.build.events.SuccessResult
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.replaceService
import java.util.concurrent.CopyOnWriteArrayList

/** What the Build and Sync tool windows are told: the entries, their places and how the build ended. */
class TazelBuildWindowTest : TazelPlatformTestCase() {
    private val events = CopyOnWriteArrayList<BuildEvent>()
    private val listener = BuildProgressListener { _, event -> events += event }

    // Tests get a view manager that drops every event; the real one passes them to its listeners.
    private fun build() {
        val manager = BuildViewManager(project)
        Disposer.register(testRootDisposable, manager)
        project.replaceService(BuildViewManager::class.java, manager, testRootDisposable)
        manager.addListener(listener, testRootDisposable)
        TazelLauncher.launch(project, TazelCommand.BUILD, "//:hello", moduleRoot)
        waitFor("the build did not finish") { events.any { it is FinishBuildEvent } }
    }

    private fun sync() {
        val manager = SyncViewManager(project)
        Disposer.register(testRootDisposable, manager)
        project.replaceService(SyncViewManager::class.java, manager, testRootDisposable)
        manager.addListener(listener, testRootDisposable)
        val job = TazelSyncService.getInstance(project).requestSync("test")
        waitFor("sync did not finish") { job.isCompleted && events.any { it is FinishBuildEvent } }
    }

    private fun places() = events.filterIsInstance<FileMessageEvent>().map {
        val position = it.filePosition
        "${it.kind} ${moduleRoot.relativize(position.path)}:${position.startLine + 1}:${position.startColumn + 1} " +
            it.message
    }

    private fun messages() = events.filterIsInstance<MessageEvent>().map { "${it.kind} ${it.message}" }

    private fun result() = events.filterIsInstance<FinishBuildEvent>().single().result

    fun testCompilerErrorsAndWarningsLeadToTheirPlaces() {
        writeModule()
        fake.answer(
            "build",
            """{"kind":"action","done":1,"total":2,"description":"CC a.c","output":"a.c:4:2: warning: unused"}""" +
                "\n" +
                """{"kind":"action-failed","description":"CC main.c","command":["cc"],""" +
                """"output":"main.c:3:30: error: expected ';'"}""" + "\n" +
                """{"kind":"error","code":"E0501","message":"1 action failed"}""",
            exit = 1,
        )

        build()

        assertEquals(
            listOf("WARNING a.c:4:2 unused", "ERROR main.c:3:30 expected ';'"),
            places(),
        )
        assertTrue(result() is FailureResult)
    }

    fun testAFailedActionWithoutADiagnosticStillHasAnEntry() {
        writeModule()
        fake.answer(
            "build",
            """{"kind":"action-failed","description":"LINK hello","command":["ld"],"output":"crashed"}""",
            exit = 1,
        )

        build()

        assertEquals(listOf("ERROR LINK hello"), messages())
    }

    fun testAFailureWithoutAnyMessageStillHasAnEntry() {
        writeModule()
        fake.answer("build", "", exit = 7)

        build()

        assertEquals(listOf("ERROR tazel ended with exit code 7"), messages())
    }

    fun testABuildThatWorksSucceeds() {
        writeModule()

        build()

        assertEmpty(messages())
        assertTrue(result() is SuccessResult)
    }

    fun testProjectFileErrorsOfSyncLeadToTheirPlaces() {
        writeModule()
        fake.answer(
            "query",
            """{"kind":"error","code":"E0500","message":"BUILD.csx:2:9: CS0103: no such name\n""" +
                """lib/BUILD.csx:1: //lib:util depends on //:nope"}""",
            exit = 1,
        )

        sync()

        assertEquals(
            listOf(
                "ERROR BUILD.csx:2:9 CS0103: no such name",
                "ERROR lib/BUILD.csx:1:1 E0500: //lib:util depends on //:nope",
            ),
            places(),
        )
        assertTrue(result() is FailureResult)
    }
}
