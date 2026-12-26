// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains

import co.canonique.tazelbrains.settings.TazelConfigurable
import com.intellij.notification.Notification
import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.text.StringUtil

/** The plugin's balloons, in the notification group `Tazel` of plugin.xml. */
object TazelNotifications {
    const val GROUP_ID = "Tazel"

    private const val MAX_CONTENT_CHARS = 600

    fun offerSync(project: Project, sync: () -> Unit): Notification {
        val notification = notification(
            TazelBundle.message("notification.changed.title"),
            TazelBundle.message("notification.changed.text"),
            NotificationType.INFORMATION,
        ).addAction(NotificationAction.createSimpleExpiring(TazelBundle.message("notification.changed.sync"), sync))
        notification.notify(project)
        return notification
    }

    fun syncFailed(project: Project, message: String) {
        notification(TazelBundle.message("notification.sync.failed"), message, NotificationType.ERROR).notify(project)
    }

    /** Tazel is missing or too old: says so and offers the settings. */
    fun tazelUnavailable(project: Project, message: String) {
        notification(TazelBundle.message("notification.unavailable"), message, NotificationType.ERROR)
            .addAction(
                NotificationAction.createSimpleExpiring(TazelBundle.message("notification.open.settings")) {
                    ShowSettingsUtil.getInstance().showSettingsDialog(project, TazelConfigurable::class.java)
                },
            )
            .notify(project)
    }

    // What Tazel printed may hold markup; a notification would render it.
    private fun notification(title: String, content: String, type: NotificationType): Notification =
        NotificationGroupManager.getInstance()
            .getNotificationGroup(GROUP_ID)
            .createNotification(
                title,
                StringUtil.escapeXmlEntities(StringUtil.shortenTextWithEllipsis(content, MAX_CONTENT_CHARS, 0)),
                type,
            )
}
