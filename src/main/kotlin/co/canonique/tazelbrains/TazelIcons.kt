// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains

import com.intellij.openapi.util.IconLoader
import javax.swing.Icon

/** The plugin's icons (`src/main/resources/icons`). */
object TazelIcons {
    @JvmField
    val Tazel: Icon = IconLoader.getIcon("/icons/tazel.svg", TazelIcons::class.java)

    @JvmField
    val ProjectFile: Icon = IconLoader.getIcon("/icons/projectFile.svg", TazelIcons::class.java)

    @JvmField
    val ToolWindow: Icon = IconLoader.getIcon("/icons/toolWindow.svg", TazelIcons::class.java)
}
