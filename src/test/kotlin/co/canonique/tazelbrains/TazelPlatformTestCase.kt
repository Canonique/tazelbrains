// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains

import co.canonique.tazelbrains.settings.TazelApplicationSettings
import co.canonique.tazelbrains.settings.TazelProjectSettings
import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.HeavyPlatformTestCase
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.VfsTestUtil
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

/**
 * A `tazel` made of shell scripts in [directory]: it notes every call, and answers a command with the file
 * `<command>.out` after running `<command>.sh`, exiting with what `<command>.exit` holds.
 */
class FakeTazel(private val directory: Path) {
    val path: Path = directory.resolve("tazel")

    init {
        Files.createDirectories(directory)
        Files.writeString(
            path,
            """
            #!/bin/sh
            dir=${'$'}(dirname "${'$'}0")
            printf '%s\n' "${'$'}*" >> "${'$'}dir/calls.log"
            for argument in "${'$'}@"; do
              case "${'$'}argument" in --*) ;; *) command=${'$'}argument; break ;; esac
            done
            [ -f "${'$'}dir/${'$'}command.sh" ] && . "${'$'}dir/${'$'}command.sh"
            [ -f "${'$'}dir/${'$'}command.out" ] && cat "${'$'}dir/${'$'}command.out"
            [ -f "${'$'}dir/${'$'}command.exit" ] && exit "${'$'}(cat "${'$'}dir/${'$'}command.exit")"
            exit 0
            """.trimIndent() + "\n",
        )
        path.toFile().setExecutable(true)
        version("0.8.3")
        script(
            "ide",
            """
            for last; do :; done
            echo '[{"directory":"/m","file":"main.c","arguments":["cc","-c","main.c"]}]' > "${'$'}last"
            """.trimIndent(),
        )
    }

    fun answer(command: String, output: String, exit: Int = 0) {
        Files.writeString(directory.resolve("$command.out"), output + "\n")
        Files.writeString(directory.resolve("$command.exit"), "$exit")
    }

    /** `tazel version -o json` as Tazel 0.8.3 answers it with `--message-format=jsonl`. */
    fun version(version: String) {
        answer("version", """{"kind":"output","text":"{\"version\":\"$version\"}"}""")
    }

    fun script(command: String, text: String) {
        Files.writeString(directory.resolve("$command.sh"), text + "\n")
    }

    /** The command lines it was called with, `version` left out unless asked for. */
    fun calls(withVersion: Boolean = false): List<String> {
        val log = directory.resolve("calls.log")
        if (!Files.exists(log)) return emptyList()
        return Files.readAllLines(log).filter { withVersion || " version " !in it }
    }

    /** `tazel query` answers with these targets. */
    fun targets(vararg targets: Triple<String, String, String>) {
        val records = targets.joinToString("\n") { (kind, label, location) ->
            val record = """{\"kind\":\"$kind\",\"label\":\"$label\",\"location\":\"$location\"}"""
            """{"kind":"output","text":"$record"}"""
        }
        answer("query", records)
    }
}

/** A project on disk with a module, a fake `tazel` and trust. */
abstract class TazelPlatformTestCase : HeavyPlatformTestCase() {
    protected lateinit var moduleRoot: Path
    protected lateinit var fake: FakeTazel

    override fun setUp() {
        super.setUp()
        moduleRoot = Path.of(project.basePath!!)
        Files.createDirectories(moduleRoot)
        fake = FakeTazel(createTempDirectory().toPath())
        TazelApplicationSettings.getInstance().state.tazelPath = fake.path.toString()
        TrustedProjects.setProjectTrusted(project, true)
        fake.targets(
            Triple("CC.Executable", "//:hello", "BUILD.csx:1"),
            Triple("CC.Test", "//:hello_test", "BUILD.csx:2"),
            Triple("CC.StaticLibrary", "//lib:util", "lib/BUILD.csx:1"),
        )
    }

    /**
     * Headless runs trust every project. From here to the end of the test trust is what was last set; the property
     * cannot be set for the whole run, since opening the test's project would then ask.
     */
    protected fun distrust() {
        System.setProperty(HEADLESS_TRUST, "false")
        TrustedProjects.setProjectTrusted(project, false)
    }

    override fun tearDown() {
        try {
            System.clearProperty(HEADLESS_TRUST)
            TazelApplicationSettings.getInstance().state.tazelPath = ""
            TazelProjectSettings.getInstance(project).loadState(TazelProjectSettings.State())
        } catch (error: Throwable) {
            addSuppressedException(error)
        } finally {
            super.tearDown()
        }
    }

    /** Writes a file of the module and tells the IDE. */
    protected fun write(name: String, text: String = ""): VirtualFile {
        val file = moduleRoot.resolve(name)
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
        val virtualFile = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(file)!!
        VfsTestUtil.syncRefresh()
        return virtualFile
    }

    /** `MODULE.csx` and the two `BUILD.csx` the targets of [setUp] are declared in. */
    protected fun writeModule() {
        write("MODULE.csx", "Module(\"demo\");\n")
        write(
            "BUILD.csx",
            "CC.Executable(\"hello\", new() { Sources = [\"main.c\"] });\n" +
                "CC.Test(\"hello_test\", new() { Sources = [\"test.c\"] });\n",
        )
        write("lib/BUILD.csx", "CC.StaticLibrary(\"util\", new() { Sources = [\"util.c\"] });\n")
    }

    protected fun waitFor(what: String, condition: () -> Boolean) {
        PlatformTestUtil.waitWithEventsDispatching(what, condition, TIMEOUT_SECONDS)
    }

    protected fun file(path: String) = File(moduleRoot.toFile(), path)

    private companion object {
        const val TIMEOUT_SECONDS = 60
        const val HEADLESS_TRUST = "idea.trust.headless.disabled"
    }
}
