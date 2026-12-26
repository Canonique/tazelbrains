// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.run

import co.canonique.tazelbrains.TazelBundle
import co.canonique.tazelbrains.protocol.Label
import co.canonique.tazelbrains.protocol.TazelMessage
import co.canonique.tazelbrains.protocol.TestStatus
import com.intellij.execution.testframework.sm.ServiceMessageBuilder

/**
 * Turns Tazel's `test` and `test-log` messages into the service messages of the IDE's test view: a suite for each
 * package and a test for each test target, by node IDs, so their order does not matter.
 *
 * Tazel names test targets, not the test cases inside them, and prints the results when all tests have run.
 */
class TazelTestEvents {
    private val logs = HashMap<String, String>()
    private val suites = LinkedHashSet<String>()

    /** The service messages [message] stands for, possibly none. */
    fun convert(message: TazelMessage): List<String> = when (message) {
        is TazelMessage.TestLog -> {
            logs[message.label] = message.log
            emptyList()
        }

        is TazelMessage.Test -> test(message)

        else -> emptyList()
    }

    /** Closes the suites; after it the converter is ready for another command. */
    fun finish(): List<String> {
        val finished = suites.map { suite ->
            ServiceMessageBuilder.testSuiteFinished(suite).addAttribute(NODE_ID, suiteId(suite)).toString()
        }
        suites.clear()
        logs.clear()
        return finished
    }

    private fun test(message: TazelMessage.Test): List<String> {
        val label = Label.parse(message.label)
        val suite = label?.packageLabel.orEmpty().ifEmpty { message.label }
        val name = label?.name ?: message.label
        val result = ArrayList<String>()

        if (suites.add(suite)) {
            result += ServiceMessageBuilder.testSuiteStarted(suite)
                .addAttribute(NODE_ID, suiteId(suite))
                .addAttribute(PARENT_ID, ROOT_ID)
                .toString()
        }
        fun event(builder: ServiceMessageBuilder) = builder.addAttribute(NODE_ID, message.label)

        result += event(ServiceMessageBuilder.testStarted(name))
            .addAttribute(PARENT_ID, suiteId(suite))
            .addAttribute("locationHint", "${TazelTestLocator.PROTOCOL}://${message.label}")
            .toString()
        val note = when (message.status) {
            TestStatus.CACHED -> TazelBundle.message("test.cached")
            TestStatus.FLAKY -> TazelBundle.message("test.flaky")
            else -> null
        }
        val output = listOfNotNull(note?.plus("\n"), logs.remove(message.label)).joinToString("")
        if (output.isNotEmpty()) {
            result += event(ServiceMessageBuilder.testStdOut(name)).addAttribute("out", output).toString()
        }
        if (!message.status.isPass) {
            val reason = when (message.status) {
                TestStatus.TIMED_OUT -> TazelBundle.message("test.timed.out")
                TestStatus.NOT_BUILT -> TazelBundle.message("test.not.built")
                else -> TazelBundle.message("test.failed")
            }
            result += event(ServiceMessageBuilder.testFailed(name)).addAttribute("message", reason).toString()
        }
        val millis = message.seconds?.takeIf { it >= 0 && it.isFinite() }?.let { (it * 1000).toLong() }
        val finished = event(ServiceMessageBuilder.testFinished(name))
        millis?.let { finished.addAttribute("duration", it.toString()) }
        result += finished.toString()
        return result
    }

    private fun suiteId(suite: String) = "suite:$suite"

    companion object {
        private const val NODE_ID = "nodeId"
        private const val PARENT_ID = "parentNodeId"
        private const val ROOT_ID = "0"

        /** [text] with what would start a service message broken apart. */
        fun defuse(text: String): String = text.replace("##teamcity[", "## teamcity[")
    }
}
