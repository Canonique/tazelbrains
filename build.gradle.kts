// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType
import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.intellij.platform.gradle.tasks.VerifyPluginTask.FailureLevel
import org.jetbrains.kotlin.gradle.dsl.JvmDefaultMode

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.intellij.platform")
    id("org.jetbrains.kotlinx.kover")
    id("org.jetbrains.dokka")
}

kotlin {
    jvmToolchain(25)
    compilerOptions {
        // Without the bridges, a class that implements a platform interface overrides only what it writes, so the
        // plugin verifier does not see deprecated or experimental methods "overridden" by the compiler.
        jvmDefault = JvmDefaultMode.NO_COMPATIBILITY
        allWarningsAsErrors = true
    }
}

val ktlint = configurations.create("ktlint")

dependencies {
    testImplementation("junit:junit:4.13.2")

    ktlint("com.pinterest.ktlint:ktlint-cli:1.8.0") {
        attributes {
            attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
        }
    }

    intellijPlatform {
        intellijIdea(providers.gradleProperty("platformVersion"))
        // The Build and Sync tool windows (com.intellij.build) and the test view are platform modules of their own.
        bundledModule("intellij.platform.buildView")
        bundledModule("intellij.platform.smRunner")
        bundledModule("intellij.platform.testRunner")
        testFramework(TestFrameworkType.Platform)
    }
}

intellijPlatform {
    // Pure Kotlin, no GUI forms: nothing to instrument, and coverage then sees the classes as compiled.
    instrumentCode = false
    // It would start a headless IDE on every build to index one small settings page.
    buildSearchableOptions = false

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
            // The platform named in gradle.properties. `-PverifyRecommended` adds every later release of it and
            // `-PverifyCLion=<version>` adds CLion, the IDE most Tazel users are in.
            current()
            if (providers.gradleProperty("verifyRecommended").isPresent) recommended()
            providers.gradleProperty("verifyCLion").orNull?.let { create(IntelliJPlatformType.CLion, it) }
        }
        failureLevel = listOf(
            FailureLevel.COMPATIBILITY_PROBLEMS,
            FailureLevel.DEPRECATED_API_USAGES,
            FailureLevel.SCHEDULED_FOR_REMOVAL_API_USAGES,
            FailureLevel.INTERNAL_API_USAGES,
            FailureLevel.OVERRIDE_ONLY_API_USAGES,
            FailureLevel.NON_EXTENDABLE_API_USAGES,
            FailureLevel.MISSING_DEPENDENCIES,
            FailureLevel.INVALID_PLUGIN,
            FailureLevel.PLUGIN_STRUCTURE_WARNINGS,
            FailureLevel.NOT_DYNAMIC,
        )
    }

    // Used by `signPlugin` and `publishPlugin`, which nothing runs on its own.
    signing {
        certificateChain = providers.environmentVariable("CERTIFICATE_CHAIN")
        privateKey = providers.environmentVariable("PRIVATE_KEY")
        password = providers.environmentVariable("PRIVATE_KEY_PASSWORD")
    }
    publishing {
        token = providers.environmentVariable("PUBLISH_TOKEN")
        // 0.1.0-alpha.1 goes to the channel "alpha", a release without a suffix to the default one.
        channels =
            providers.gradleProperty("version").map { listOf(it.substringAfter('-', "default").substringBefore('.')) }
    }
}

tasks {
    // Whoever gets the plugin gets its license with it.
    processResources {
        from("LICENSE.txt") { into("META-INF") }
        from("PATENTS.md") { into("META-INF") }
        from("LICENSES") { into("META-INF/LICENSES") }
    }

    test {
        // The platform test framework needs a headless AWT and its own temp/system directories.
        systemProperty("java.awt.headless", "true")
        maxHeapSize = "1g"
        testLogging {
            events("failed", "skipped")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }

    val ktlintCheck = register<JavaExec>("ktlintCheck") {
        group = "verification"
        description = "Checks the Kotlin code style."
        classpath = ktlint
        mainClass = "com.pinterest.ktlint.Main"
        args("src/**/*.kt", "*.kts")
    }

    register<JavaExec>("ktlintFormat") {
        group = "formatting"
        description = "Formats the Kotlin code."
        classpath = ktlint
        mainClass = "com.pinterest.ktlint.Main"
        jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
        args("--format", "src/**/*.kt", "*.kts")
    }

    check {
        dependsOn(ktlintCheck)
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
