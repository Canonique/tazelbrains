// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.run

import co.canonique.tazelbrains.TazelPlatformTestCase
import co.canonique.tazelbrains.cli.TazelCommand
import co.canonique.tazelbrains.editor.TazelDeclarations
import co.canonique.tazelbrains.model.TazelSyncService
import co.canonique.tazelbrains.settings.TazelApplicationSettings
import co.canonique.tazelbrains.settings.TazelProjectSettings
import com.intellij.execution.ExecutionException
import com.intellij.execution.RunManager
import com.intellij.execution.actions.ConfigurationContext
import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.execution.process.ProcessEvent
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.process.ProcessListener
import com.intellij.execution.process.ProcessOutputTypes
import com.intellij.execution.runners.ExecutionEnvironmentBuilder
import com.intellij.execution.runners.ProgramRunner
import com.intellij.execution.testframework.sm.runner.ui.SMTRunnerConsoleView
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.JDOMUtil
import com.intellij.openapi.util.Key
import com.intellij.psi.PsiManager
import com.intellij.psi.search.GlobalSearchScope
import org.jdom.Element
import java.nio.file.Files

class TazelRunTest : TazelPlatformTestCase() {
    private fun settings(command: TazelCommand, label: String) =
        TazelLauncher.settingsFor(project, command, label, moduleRoot)

    private fun configuration(command: TazelCommand, label: String) =
        settings(command, label).configuration as TazelRunConfiguration

    /** What a run printed, stdout and stderr together and apart, and its exit code. */
    private class Output : ProcessListener {
        val stdout = StringBuffer()
        val stderr = StringBuffer()
        val all = StringBuffer()

        override fun onTextAvailable(event: ProcessEvent, outputType: Key<*>) {
            all.append(event.text)
            if (outputType == ProcessOutputTypes.STDOUT) stdout.append(event.text)
            if (outputType == ProcessOutputTypes.STDERR) stderr.append(event.text)
        }
    }

    private class Run(val handler: ProcessHandler, val console: Any, val output: Output)

    private fun start(configuration: TazelRunConfiguration): Run {
        val executor = DefaultRunExecutor.getRunExecutorInstance()
        val environment = ExecutionEnvironmentBuilder.create(executor, configuration).build()
        val result = configuration.getState(executor, environment)
            .execute(executor, ProgramRunner.findRunnerById("TazelProgramRunner")!!)!!
        val console = result.executionConsole
        Disposer.register(testRootDisposable, console)
        val output = Output()
        result.processHandler.addProcessListener(output)
        result.processHandler.startNotify()
        return Run(result.processHandler, console, output)
    }

    private fun finish(run: Run): Int {
        waitFor("the run did not end") { run.handler.isProcessTerminated }
        return run.handler.exitCode!!
    }

    fun testBuildPrintsMessagesAsText() {
        writeModule()
        fake.answer("build", """{"kind":"action","done":1,"total":1,"description":"CC main.c"}""")

        val run = start(configuration(TazelCommand.BUILD, "//:hello"))

        assertEquals(0, finish(run))
        assertTrue(run.output.all.toString(), "> tazel --message-format=jsonl build //:hello" in run.output.all)
        assertTrue("[1/1] CC main.c" in run.output.stdout)
        assertEquals("--message-format=jsonl build //:hello", fake.calls().single())
    }

    fun testAFailedBuildShowsTheCompilersWordsAndItsExitCode() {
        writeModule()
        fake.answer(
            "build",
            """{"kind":"action-failed","description":"CC main.c","command":["cc"],""" +
                """"output":"main.c:3:30: error: expected ';'"}""" + "\n" +
                """{"kind":"error","code":"E0501","message":"1 action failed"}""",
            exit = 1,
        )
        fake.script("build", "echo trouble >&2")

        val run = start(configuration(TazelCommand.BUILD, "//:hello"))

        assertEquals(1, finish(run))
        assertTrue("main.c:3:30: error" in run.output.stderr)
        assertTrue("trouble" in run.output.stderr)
    }

    fun testRunBuildsFirstAndPassesTheProgramThrough() {
        writeModule()
        fake.script("run", "read line; echo \"got \$line \$*\"; echo oops >&2; exit 3")
        val configuration = configuration(TazelCommand.RUN, "//:hello")
        configuration.options.programArguments = "-v \"two words\""
        configuration.options.mode = "release"

        val run = start(configuration)
        waitFor("the program did not start") { "> tazel --message-format=script-friendly-stdio" in run.output.all }
        waitFor("the program's input is not there") {
            run.handler.processInput!!.write("typed\n".toByteArray())
            run.handler.processInput!!.flush()
            run.handler.isProcessTerminated
        }

        assertEquals(3, finish(run))
        assertTrue(run.output.all.toString(), "got typed" in run.output.stdout)
        assertTrue("two words" in run.output.stdout)
        assertTrue("oops" in run.output.all)
        assertEquals(
            listOf(
                "--message-format=jsonl build //:hello --mode=release",
                "--message-format=script-friendly-stdio --quiet run //:hello --mode=release -- -v two words",
            ),
            fake.calls(),
        )
    }

    fun testRunDoesNotStartTheProgramWhenTheBuildFails() {
        writeModule()
        fake.answer("build", """{"kind":"error","message":"no"}""", exit = 1)

        assertEquals(1, finish(start(configuration(TazelCommand.RUN, "//:hello"))))

        assertEquals(1, fake.calls().size)
    }

    fun testStoppingEndsTheProgram() {
        writeModule()
        fake.script("run", "echo started; sleep 60")

        val run = start(configuration(TazelCommand.RUN, "//:hello"))
        waitFor("the program did not start") { "started" in run.output.stdout }
        run.handler.destroyProcess()

        assertEquals(130, finish(run))
    }

    fun testStoppingEndsABuild() {
        writeModule()
        fake.script("build", "touch \"\$dir/building\"; sleep 60")

        val run = start(configuration(TazelCommand.BUILD, "//:hello"))
        waitFor("the build did not start") { fake.calls().isNotEmpty() }
        run.handler.destroyProcess()

        assertEquals(130, finish(run))
    }

    fun testDetachingStopsTheCommandToo() {
        writeModule()
        fake.script("build", "sleep 60")

        val run = start(configuration(TazelCommand.BUILD, "//:hello"))
        waitFor("the build did not start") { fake.calls().isNotEmpty() }
        assertFalse(run.handler.detachIsDefault())
        run.handler.detachProcess()

        waitFor("not detached") { run.handler.isProcessTerminated }
    }

    fun testShowsTestResultsInTheTestView() {
        writeModule()
        fake.answer(
            "test",
            """{"kind":"test-log","label":"//:hello_test","log":"expected 1\n##teamcity[testFailed name='x']"}""" +
                "\n" + """{"kind":"test","label":"//:hello_test","status":"failed","seconds":0.5}""" + "\n" +
                """{"kind":"test","label":"//lib:util_test","status":"passed","seconds":0.1}""" + "\n" +
                """{"kind":"test-summary","passed":1,"failed":1,"total":2}""",
            exit = 1,
        )

        val run = start(configuration(TazelCommand.TEST, "//..."))
        assertEquals(1, finish(run))

        val root = (run.console as SMTRunnerConsoleView).resultsViewer.testsRootNode
        waitFor("the tests did not arrive: ${run.output.all}") { root.allTests.count { it.isLeaf } >= 2 }
        val tests = root.allTests.filter { it.isLeaf && it.parent != null }.associateBy { it.name }
        assertEquals(setOf("hello_test", "util_test"), tests.keys)
        assertTrue(tests.getValue("hello_test").isDefect)
        assertTrue(tests.getValue("util_test").isPassed)
        assertEquals("tazel:////:hello_test", tests.getValue("hello_test").locationUrl)
    }

    fun testLeadsFromATestToItsDeclaration() {
        writeModule()
        val scope = GlobalSearchScope.allScope(project)
        assertEmpty(TazelTestLocator.getLocation("tazel", "//:hello_test", project, scope))
        val job = TazelSyncService.getInstance(project).requestSync("test")
        waitFor("sync did not finish") { job.isCompleted }

        val location = TazelTestLocator.getLocation("tazel", "//:hello_test", project, scope).single()

        assertEquals("\"hello_test\"", location.psiElement.text)
        assertEmpty(TazelTestLocator.getLocation("other", "//:hello_test", project, scope))
        assertEmpty(TazelTestLocator.getLocation("tazel", "//:none", project, scope))
    }

    fun testFindsADeclarationByItsLineWhenTheTextDoesNotNameIt() {
        write("MODULE.csx")
        val file = write("BUILD.csx", "// made in a loop\n  Declare(\"x\");\n")
        fake.targets(
            Triple("CC.Test", "//:made", "BUILD.csx:2"),
            Triple("CC.Test", "//:far", "BUILD.csx:99"),
            Triple("CC.Test", "//:gone", "missing/BUILD.csx:1"),
            Triple("CC.Test", "//:outside", "../BUILD.csx:1"),
        )
        val job = TazelSyncService.getInstance(project).requestSync("test")
        waitFor("sync did not finish") { job.isCompleted }
        val workspace = TazelSyncService.getInstance(project).workspace!!
        fun element(label: String) = TazelDeclarations.find(project, moduleRoot, workspace.target(label)!!)

        assertEquals("Declare", element("//:made")?.text)
        assertEquals(PsiManager.getInstance(project).findFile(file), element("//:made")?.containingFile)
        assertNotNull(element("//:far"))
        assertNull(element("//:gone"))
        assertNull(element("//:outside"))
    }

    fun testRefusesAnUntrustedProject() {
        writeModule()
        val configuration = configuration(TazelCommand.BUILD, "//:hello")
        distrust()

        assertThrows(ExecutionException::class.java) { start(configuration) }
        assertEmpty(fake.calls(withVersion = true))
    }

    fun testSaysThatThereIsNoModule() {
        val run = start(configuration(TazelCommand.BUILD, "//:hello"))

        assertEquals(1, finish(run))
        assertTrue("MODULE.csx" in run.output.stderr)
        assertEmpty(fake.calls(withVersion = true))
    }

    fun testSaysThatTazelIsMissing() {
        writeModule()
        TazelApplicationSettings.getInstance().state.tazelPath = "/nowhere/tazel"

        val run = start(configuration(TazelCommand.BUILD, "//:hello"))

        assertEquals(1, finish(run))
        assertTrue("/nowhere/tazel" in run.output.stderr)
    }

    fun testUsesTheModuleDirectoryOfTheConfiguration() {
        writeModule()
        write("inner/MODULE.csx")
        val configuration = configuration(TazelCommand.BUILD, "//:hello")
        configuration.options.moduleDirectory = "inner"
        fake.script("build", "pwd >> \"\$dir/directory\"")

        assertEquals(0, finish(start(configuration)))

        assertTrue(Files.readString(fake.path.resolveSibling("directory")).trim().endsWith("/inner"))
    }

    fun testSaysWhatIsWrongWithAConfiguration() {
        val configuration = configuration(TazelCommand.BUILD, "//:hello")
        fun problem(change: TazelRunConfigurationOptions.() -> Unit): String? {
            val options = configuration.options
            options.command = "build"
            options.targets = "//:hello"
            options.mode = ""
            options.platform = ""
            options.extraArguments = ""
            options.change()
            return configuration.problem()
        }
        assertNull(problem { })
        assertNull(
            problem {
                platform = "//platforms:board"
                mode = "debug"
            },
        )
        assertNotNull(problem { targets = " " })
        assertNotNull(problem { targets = "--nocache" })
        assertNotNull(
            problem {
                command = "run"
                targets = "//:a //:b"
            },
        )
        assertNotNull(
            problem {
                command = "run"
                targets = "//..."
            },
        )
        assertNotNull(problem { mode = "fast" })
        assertNotNull(problem { platform = "a b" })
        assertNotNull(problem { extraArguments = "--message-format=json" })

        TazelProjectSettings.getInstance(project).state.extraArguments = "--jobs=1"
        assertNull(problem { extraArguments = "--x" })
        assertEquals(listOf("--jobs=1", "--x"), configuration.extraArguments)

        configuration.options.targets = ""
        assertThrows(com.intellij.execution.configurations.RuntimeConfigurationError::class.java) {
            configuration.checkConfiguration()
        }
        assertNull(configuration.suggestedName())
        val executor = DefaultRunExecutor.getRunExecutorInstance()
        assertThrows(ExecutionException::class.java) {
            configuration.getState(executor, ExecutionEnvironmentBuilder.create(executor, configuration).build())
        }
    }

    fun testKeepsItsFields() {
        val configuration = configuration(TazelCommand.COVERAGE, "//...")
        configuration.options.mode = "release"
        configuration.options.platform = "linux-amd64"
        configuration.options.programArguments = "a"
        val element = Element("configuration")
        configuration.writeExternal(element)

        val template = TazelRunConfigurationType.getInstance().createTemplateConfiguration(project)
        template.readExternal(element)
        val copy = template as TazelRunConfiguration

        assertEquals(JDOMUtil.write(element), TazelCommand.COVERAGE, copy.command)
        assertEquals(listOf("//..."), copy.targets)
        assertEquals("release", copy.mode)
        assertEquals("linux-amd64", copy.platform)
        assertEquals(listOf("a"), copy.programArguments)
        assertEquals("coverage //...", configuration.suggestedName())
    }

    fun testTheEditorShowsAndTakesEveryField() {
        val configuration = configuration(TazelCommand.TEST, "//...")
        configuration.options.mode = "debug"
        val editor = configuration.configurationEditor as TazelRunConfigurationEditor
        Disposer.register(testRootDisposable, editor)
        editor.component
        editor.resetFrom(configuration)

        assertEquals("test", editor.command.selectedItem)
        assertEquals("//...", editor.targets.text)
        editor.command.selectedItem = "run"
        editor.targets.text = " //:hello "
        editor.mode.selectedItem = "release"
        editor.platform.text = "linux-arm64"
        editor.extraArguments.text = "--jobs=2"
        editor.programArguments.text = "x"
        editor.moduleDirectory.text = "inner"
        editor.applyTo(configuration)

        assertEquals(TazelCommand.RUN, configuration.command)
        assertEquals(listOf("//:hello"), configuration.targets)
        assertEquals("release", configuration.mode)
        assertEquals("linux-arm64", configuration.platform)
        assertEquals("inner", configuration.options.moduleDirectory)
    }

    fun testTheLauncherReusesAConfiguration() {
        writeModule()
        val first = settings(TazelCommand.BUILD, "//:hello")

        assertSame(first, settings(TazelCommand.BUILD, "//:hello"))
        assertNotSame(first, settings(TazelCommand.TEST, "//:hello"))
        assertEquals("build //:hello", first.name)
        assertTrue(first.isTemporary)
        assertEquals("", (first.configuration as TazelRunConfiguration).options.moduleDirectory.orEmpty())
        val elsewhere = TazelLauncher.settingsFor(project, TazelCommand.BUILD, "//:hello", moduleRoot.resolve("x"))
        assertEquals(
            moduleRoot.resolve("x").toString(),
            (elsewhere.configuration as TazelRunConfiguration).options.moduleDirectory,
        )
    }

    fun testLaunchingSelectsTheConfigurationAndRunsIt() {
        writeModule()

        TazelLauncher.launch(project, TazelCommand.BUILD, "//:hello", moduleRoot)

        assertEquals("build //:hello", RunManager.getInstance(project).selectedConfiguration?.name)
        waitFor("tazel was not run") { fake.calls().any { " build " in it } }
    }

    fun testTheRunnerRunsOnlyTazelConfigurationsAndOnlyThem() {
        val runner = ProgramRunner.findRunnerById("TazelProgramRunner")!!
        val configuration = configuration(TazelCommand.BUILD, "//:hello")
        assertTrue(runner.canRun(DefaultRunExecutor.EXECUTOR_ID, configuration))
        assertFalse(runner.canRun("Debug", configuration))
    }

    fun testMakesAConfigurationFromADeclaration() {
        writeModule()
        val file = write("BUILD.csx", "CC.Test(\"hello_test\", new());\n")
        val psi = PsiManager.getInstance(project).findFile(file)!!
        val element = psi.findElementAt(psi.text.indexOf("\"hello_test\""))!!
        val context = ConfigurationContext(element)

        val settings = context.configurationsFromContext.orEmpty()
            .map { it.configurationSettings }
            .single { it.configuration is TazelRunConfiguration }
        val configuration = settings.configuration as TazelRunConfiguration

        assertEquals(TazelCommand.TEST, configuration.command)
        assertEquals(listOf("//:hello_test"), configuration.targets)
        assertTrue(TazelRunConfigurationProducer().isConfigurationFromContext(configuration, context))
        configuration.options.targets = "//:other"
        assertFalse(TazelRunConfigurationProducer().isConfigurationFromContext(configuration, context))
        val nothing = ConfigurationContext(psi.findElementAt(0)!!)
        assertFalse(TazelRunConfigurationProducer().isConfigurationFromContext(configuration, nothing))
    }

    fun testMakesPlacesInTheOutputClickable() {
        writeModule()
        write("main.c", "int x\n")
        val filter = TazelConsoleFilter(project) { moduleRoot }
        fun links(line: String) = filter.applyFilter(line, line.length)?.resultItems.orEmpty()

        assertEquals(1, links("main.c:1:5: error: x").size)
        assertEquals(1, links("BUILD.csx:1: broken").size)
        assertEmpty(links("nothing.c:1: error"))
        assertEmpty(links("no place here"))
        assertEmpty(links("x".repeat(5000)))
        assertNull(TazelConsoleFilter(project) { null }.applyFilter("main.c:1:1", 10))
    }
}
