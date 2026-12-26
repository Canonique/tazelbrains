// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.settings

import co.canonique.tazelbrains.TazelNotifications
import co.canonique.tazelbrains.TazelPlatformTestCase
import co.canonique.tazelbrains.model.SyncState
import co.canonique.tazelbrains.model.TazelSyncService
import com.intellij.openapi.ui.DialogPanel
import com.intellij.openapi.util.Disposer
import com.intellij.util.ui.UIUtil
import kotlinx.coroutines.runBlocking
import javax.swing.JCheckBox
import javax.swing.JTextField

class TazelSettingsTest : TazelPlatformTestCase() {
    private fun configurable(): Pair<TazelConfigurable, DialogPanel> {
        val configurable = TazelConfigurable(project)
        val panel = configurable.createComponent() as DialogPanel
        Disposer.register(testRootDisposable) { configurable.disposeUIResources() }
        return configurable to panel
    }

    fun testSaysWhichTazelItFound() {
        val (configurable, _) = configurable()

        waitFor("nothing was detected") { "0.8.3" in configurable.status.text }

        assertTrue(fake.path.toString() in configurable.status.text)
    }

    fun testAsksNoVersionInAnUntrustedProject() {
        distrust()
        val (configurable, _) = configurable()

        waitFor("nothing was detected") { fake.path.toString() in configurable.status.text }

        assertEmpty(fake.calls(withVersion = true))
    }

    fun testSaysThatTazelIsMissing() {
        TazelApplicationSettings.getInstance().state.tazelPath = "/nowhere/tazel"
        val (configurable, _) = configurable()

        val text = runBlocking { configurable.describe(trusted = true) }

        assertTrue(text, "/nowhere/tazel" in text)
    }

    fun testAppliesWhatWasChangedAndSyncs() {
        writeModule()
        val (configurable, panel) = configurable()
        val settings = TazelProjectSettings.getInstance(project).state
        configurable.reset()
        assertFalse(configurable.isModified)
        configurable.apply()
        assertEquals(SyncState.NotSynced, TazelSyncService.getInstance(project).state.value)

        val checkBox = UIUtil.findComponentsOfType(panel, JCheckBox::class.java).single()
        checkBox.isSelected = false
        val fields = UIUtil.findComponentsOfType(panel, JTextField::class.java)
        // The further arguments are the last text field.
        fields.last().text = " --jobs=2 "
        assertTrue(configurable.isModified)
        configurable.apply()

        assertFalse(settings.syncOnOpen)
        assertEquals("--jobs=2", settings.extraArguments)
        waitFor("applying did not sync") {
            TazelSyncService.getInstance(project).state.value is SyncState.Synced
        }
    }

    fun testKeepsSettings() {
        val settings = TazelProjectSettings.getInstance(project)
        settings.state.onProjectFileChange = ProjectFileChangeAction.SYNC
        settings.state.compilationDatabaseLocation = CompilationDatabaseLocation.MODULE_ROOT
        settings.state.moduleDirectory = "sub"

        val copy = TazelProjectSettings()
        copy.loadState(settings.state)

        assertEquals(ProjectFileChangeAction.SYNC, copy.state.onProjectFileChange)
        assertEquals(CompilationDatabaseLocation.MODULE_ROOT, copy.state.compilationDatabaseLocation)
        assertEquals("sub", copy.state.moduleDirectory)
    }

    fun testNotificationsEscapeWhatTazelPrinted() {
        val offer = TazelNotifications.offerSync(project) {}
        assertEquals(1, offer.actions.size)
        offer.expire()
        TazelNotifications.syncFailed(project, "<b>x</b>")
        TazelNotifications.tazelUnavailable(project, "missing")
    }
}
