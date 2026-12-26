// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.cli

import co.canonique.tazelbrains.protocol.TazelMessage
import com.intellij.execution.configurations.GeneralCommandLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.StringReader

class TazelCliExecuteTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Before
    fun needsAShell() = assumeTrue(File("/bin/sh").canExecute())

    private fun shell(script: String) = GeneralCommandLine("/bin/sh", "-c", script)
        .withWorkingDirectory(folder.root.toPath())

    @Test
    fun readsMessagesStderrAndTheExitCode() = runBlocking {
        val heard = ArrayList<TazelMessage>()
        val errors = StringBuilder()
        val result = TazelCli.execute(
            shell("echo '{\"kind\":\"output\",\"text\":\"a\"}'; printf 'plain\\r\\nlast'; echo oops >&2; exit 3"),
            onStderr = { errors.append(it) },
        ) { heard += it }
        assertEquals(3, result.exitCode)
        assertFalse(result.succeeded)
        assertEquals(listOf("a"), result.outputLines)
        assertEquals(heard, result.messages)
        assertEquals(TazelMessage.Text("plain"), result.messages[1])
        assertEquals("oops\n", result.stderr)
        assertEquals("oops\n", errors.toString())
        assertTrue(result.errors.isEmpty())
    }

    @Test
    fun keepsNothingWhenAskedNotTo() = runBlocking {
        val result = TazelCli.execute(shell("echo x"), keepMessages = false)
        assertTrue(result.succeeded)
        assertTrue(result.messages.isEmpty())
    }

    @Test
    fun boundsStderr() = runBlocking {
        val result = TazelCli.execute(shell("head -c 3000000 /dev/zero | tr '\\0' x >&2"))
        assertTrue(result.stderr.length < 1_100_000)
        assertTrue(result.stderr.endsWith("[stderr truncated]"))
    }

    @Test
    fun saysThatAProgramCannotBeStarted() {
        assertThrows(TazelUnavailableException::class.java) {
            runBlocking { TazelCli.execute(GeneralCommandLine(folder.root.path + "/missing")) }
        }
    }

    @Test
    fun cancellingEndsTheProcessAndWhatItStarted(): Unit = runBlocking {
        val pidFile = File(folder.root, "pid")
        val job = launch(Dispatchers.Default) {
            TazelCli.execute(shell("sleep 60 & echo $! > pid; wait"))
        }
        withTimeout(10_000) {
            while (!pidFile.exists() || pidFile.readText().isBlank()) delay(20)
        }
        val child = ProcessHandle.of(pidFile.readText().trim().toLong()).orElse(null)
        withTimeout(10_000) { job.cancelAndJoin() }
        withTimeout(10_000) {
            while (child?.isAlive == true) delay(20)
        }
    }

    @Test
    fun readsLines() {
        val lines = ArrayList<String>()
        TazelCli.readLines(StringReader("a\r\n\nb")) { lines += it }
        assertEquals(listOf("a", "", "b"), lines)
    }
}
