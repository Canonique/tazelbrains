// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

import org.jetbrains.intellij.platform.gradle.TestFrameworkType

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.intellij.platform")
    id("org.jetbrains.kotlinx.kover")
    id("org.jetbrains.dokka")
}

kotlin {
    jvmToolchain(25)
}

dependencies {
    testImplementation("junit:junit:4.13.2")

    intellijPlatform {
        intellijIdea(providers.gradleProperty("platformVersion"))
        // C# editing of MODULE.csx / BUILD.csx goes through LSP4IJ (EPL-2.0, a dependency plugin, not bundled).
        plugin("com.redhat.devtools.lsp4ij", providers.gradleProperty("lsp4ijVersion").get())
        // The Build and Sync tool windows (com.intellij.build) are a platform module of their own since 2025.
        bundledModule("intellij.platform.buildView")
        testFramework(TestFrameworkType.Platform)
    }
}

intellijPlatform {
    pluginConfiguration {
        id = "co.canonique.tazelbrains"
        name = "TazelBrains"
        version = providers.gradleProperty("version")
        vendor {
            name = "Canonique"
            email = "contact@canonique.co"
            url = "https://tazel.net"
        }
        ideaVersion {
            sinceBuild = providers.gradleProperty("pluginSinceBuild")
            untilBuild = provider { null }
        }
    }

    pluginVerification {
        ides {
            recommended()
        }
    }
}

tasks {
    test {
        // The platform test framework needs a headless AWT and its own temp/system directories.
        systemProperty("java.awt.headless", "true")
    }
}

kover {
    reports {
        total {
            xml {
                onCheck = true
            }
        }
    }
}
