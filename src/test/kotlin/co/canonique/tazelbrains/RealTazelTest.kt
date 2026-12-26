// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains

import co.canonique.tazelbrains.cli.TazelCli
import co.canonique.tazelbrains.cli.TazelCommand
import co.canonique.tazelbrains.cli.TazelExecutableLocator
import co.canonique.tazelbrains.cli.TazelInvocation
import co.canonique.tazelbrains.cli.TazelResult
import co.canonique.tazelbrains.cli.TazelVersion
import co.canonique.tazelbrains.model.LoadResult
import co.canonique.tazelbrains.model.WorkspaceLoader
import co.canonique.tazelbrains.protocol.ProblemParser
import co.canonique.tazelbrains.protocol.TazelMessage
import co.canonique.tazelbrains.protocol.TestStatus
import com.intellij.execution.configurations.GeneralCommandLine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Path

/**
 * The plugin's command lines and parsers against the installed `tazel`, with a tiny C module. Skipped when there is
 * no `tazel`. It needs a C compiler, as Tazel does.
 */
class RealTazelTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var tazel: Path? = null
    private lateinit var module: Path

    @Before
    fun writeTheModule() {
        val found = TazelExecutableLocator(System.getenv())
            .locate("tazel", null, TazelExecutableLocator.defaultTazelPlaces())
        tazel = (found as? TazelExecutableLocator.Result.Found)?.path
        assumeTrue("tazel is not installed", tazel != null)

        module = folder.newFolder("module").toPath()
        file(
            "MODULE.csx",
            "using Canonique.Tazel.Dsl.Module.Prelude;\n" +
                "module = Module.Define(new() { Group = \"co.example\", Name = \"tiny\", Version = \"0.1.0\" });\n",
        )
        file(
            "BUILD.csx",
            "using Canonique.Tazel.Dsl.Build.Prelude;\n" +
                "CC.Executable(\"hello\", new() { Sources = [\"main.c\"] });\n" +
                "CC.Test(\"good_test\", new() { Sources = [\"good.c\"] });\n" +
                "CC.Test(\"bad_test\", new() { Sources = [\"bad.c\"] });\n",
        )
        file("main.c", "#include <stdio.h>\nint main(void) { puts(\"hi\"); return 3; }\n")
        file("good.c", "int main(void) { return 0; }\n")
        file("bad.c", "#include <stdio.h>\nint main(void) { puts(\"expected 1\"); return 1; }\n")
    }

    private fun file(name: String, text: String) = File(module.toFile(), name).writeText(text)

    private fun run(invocation: TazelInvocation): TazelResult = runBlocking {
        val command = GeneralCommandLine(listOf(tazel.toString()) + invocation.toArguments())
            .withWorkingDirectory(module)
            .withEnvironment("TAZEL_HOME", File(folder.root, "home").path)
        TazelCli.execute(command)
    }

    private fun command(command: TazelCommand, target: String) =
        run(TazelInvocation.forCommand(command, listOf(target), null, null, emptyList()))

    @Test
    fun theInstalledTazelWorksWithThePlugin() {
        val version = TazelVersion.fromMessages(run(TazelInvocation.version()).messages)
        assertTrue("$version", version!! >= TazelVersion.MINIMUM)

        val database = module.resolve(".tazel/ide/compile_commands.json")
        val result = runBlocking { WorkspaceLoader(::run).load(module, database) }
        assertTrue("$result", result is LoadResult.Loaded)
        val loaded = result as LoadResult.Loaded
        assertNull(loaded.warning?.message, loaded.warning)
        assertEquals(
            listOf("//:bad_test", "//:good_test", "//:hello"),
            loaded.workspace.targets.map { it.label.toString() },
        )
        assertEquals(2, loaded.workspace.target("//:hello")?.location?.line)
        assertTrue(loaded.workspace.compileCommandOf(module.resolve("main.c")) != null)

        val build = command(TazelCommand.BUILD, "//:hello")
        assertTrue(build.stderr, build.succeeded)

        val tests = command(TazelCommand.TEST, "//...")
        val results = tests.messages.filterIsInstance<TazelMessage.Test>().associate { it.label to it.status }
        assertEquals(TestStatus.PASSED, results["//:good_test"])
        assertEquals(TestStatus.FAILED, results["//:bad_test"])
        assertTrue(tests.messages.any { it is TazelMessage.TestLog && "expected 1" in it.log })
        assertTrue(tests.messages.any { it is TazelMessage.TestSummary && it.failed == 1 })

        val program = run(TazelInvocation.runProgram("//:hello", null, null, emptyList(), emptyList()))
        assertEquals(3, program.exitCode)
        assertEquals(listOf("hi"), program.messages.filterIsInstance<TazelMessage.Text>().map { it.text })

        file("main.c", "int main(void) {\n    int x = 1\n    return x;\n}\n")
        val broken = command(TazelCommand.BUILD, "//:hello")
        val problem = broken.messages.flatMap(ProblemParser::fromMessage).first()
        assertEquals("main.c" to 2, problem.file to problem.line)

        file(
            "BUILD.csx",
            "using Canonique.Tazel.Dsl.Build.Prelude;\n" +
                "CC.Executable(\"hello\", new() { Nonsense = 1 });\n",
        )
        val wrong = run(TazelInvocation.query())
        val place = wrong.errors.flatMap(ProblemParser::fromScriptError).first()
        assertEquals("BUILD.csx" to 2, place.file to place.line)
    }
}
