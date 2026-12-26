// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.protocol

/**
 * One message of `tazel --message-format=jsonl`: one JSON object per line, `{"kind":"...", ...}`.
 *
 * The kinds and fields are those Tazel 0.8 writes; absent fields are left out by Tazel, so every field that is not
 * always present is nullable here. A kind this plugin does not know becomes [Unknown], never an error, so a newer
 * Tazel does not break an older plugin.
 */
sealed interface TazelMessage {
    /** The `kind` field. */
    val kind: String

    /** `status`: what Tazel is doing (loading, planning); `--quiet` drops it. */
    data class Status(val text: String) : TazelMessage {
        override val kind get() = "status"
    }

    /** `action`: an action finished, `done` of `total`, with what it printed, if anything. */
    data class Action(val done: Int, val total: Int, val description: String, val output: String?) : TazelMessage {
        override val kind get() = "action"
    }

    /** `action-failed`: an action failed, with its command line and what it printed. */
    data class ActionFailed(val description: String, val command: List<String>, val output: String?) : TazelMessage {
        override val kind get() = "action-failed"
    }

    /** `error`: what went wrong, ending the command (`E0500`, ...). */
    data class Error(val code: String?, val message: String, val help: String?) : TazelMessage {
        override val kind get() = "error"
    }

    /** `diagnostic`: a problem in a file the user wrote, with its place. Lines and columns are 1-based. */
    data class Diagnostic(
        val code: String?,
        val message: String,
        val file: String?,
        val line: Int?,
        val column: Int?,
        val width: Int?,
        val label: String?,
        val help: String?,
    ) : TazelMessage {
        override val kind get() = "diagnostic"
    }

    /** `warning`. */
    data class Warning(val message: String) : TazelMessage {
        override val kind get() = "warning"
    }

    /** `success`: the command did what it was asked. */
    data class Success(val message: String) : TazelMessage {
        override val kind get() = "success"
    }

    /** `test`: the result of one test target. */
    data class Test(val label: String, val status: TestStatus, val seconds: Double?) : TazelMessage {
        override val kind get() = "test"
    }

    /** `test-summary`: the counts after every test of the command. */
    data class TestSummary(val passed: Int, val failed: Int, val total: Int) : TazelMessage {
        override val kind get() = "test-summary"
    }

    /** `test-log`: the log of a test target, printed for a test that failed. */
    data class TestLog(val label: String, val log: String) : TazelMessage {
        override val kind get() = "test-log"
    }

    /** `output`: the output of a command (`query`, `help`, `log ...`). */
    data class Output(val text: String) : TazelMessage {
        override val kind get() = "output"
    }

    /** `table`: a table with its column names and rows of cells. */
    data class Table(val columns: List<String>, val rows: List<List<String>>) : TazelMessage {
        override val kind get() = "table"
    }

    /** A JSON object with a kind this plugin does not know; [json] is the line as it came. */
    data class Unknown(override val kind: String, val json: String) : TazelMessage

    /** A line that is not a JSON message at all, such as the output of the program of `tazel run`. */
    data class Text(val text: String) : TazelMessage {
        override val kind get() = "text"
    }
}

/** The result of a test target as `test` messages name it. */
enum class TestStatus(val wireName: String) {
    PASSED("passed"),
    CACHED("cached"),
    FLAKY("flaky"),
    FAILED("failed"),
    TIMED_OUT("timed-out"),
    NOT_BUILT("not-built"),
    ;

    /** Whether the test counts as passed (a cached or flaky pass included). */
    val isPass: Boolean get() = this == PASSED || this == CACHED || this == FLAKY

    companion object {
        /** The status of [name]; an unknown name is a failure, the conservative reading. */
        fun of(name: String?): TestStatus = entries.firstOrNull { it.wireName == name } ?: FAILED
    }
}
