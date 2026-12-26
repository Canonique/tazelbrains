// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.protocol

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive

/**
 * Reads the lines of `tazel --message-format=jsonl`.
 *
 * The parser never throws on input: a line that is not a JSON object is [TazelMessage.Text], an object without a
 * string `kind` or with fields of the wrong type is [TazelMessage.Unknown]. Tazel's output is untrusted input to the
 * IDE (a project file can make Tazel print anything), so the size of a line is bounded by [MAX_LINE_CHARS] before it
 * is parsed; a longer line is rejected rather than truncated.
 */
object JsonlParser {
    /** The longest line parsed: 16 MiB of characters, the limit Tazel itself puts on one IPC message. */
    const val MAX_LINE_CHARS: Int = 16 * 1024 * 1024

    /** Parses one line (without its line terminator). */
    fun parseLine(line: String): TazelMessage {
        require(line.length <= MAX_LINE_CHARS) { "a line of Tazel's output is longer than $MAX_LINE_CHARS characters" }
        val trimmed = line.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            return TazelMessage.Text(line)
        }

        val element = try {
            JsonParser.parseString(trimmed)
        } catch (_: JsonParseException) {
            return TazelMessage.Text(line)
        } catch (_: StackOverflowError) {
            // Gson recurses per nesting level; a hostile line can nest deeply.
            return TazelMessage.Text(line)
        }

        if (element !is JsonObject) {
            return TazelMessage.Text(line)
        }

        // Read without [string]: a "kind" of another type makes the line no message, not an error.
        val kind = (element.get("kind") as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.asString
            ?: return TazelMessage.Text(line)
        return try {
            toMessage(kind, element) ?: TazelMessage.Unknown(kind, trimmed)
        } catch (_: WrongFieldException) {
            TazelMessage.Unknown(kind, trimmed)
        }
    }

    /** Parses every line of [text]. */
    fun parseAll(text: String): List<TazelMessage> =
        text.lineSequence().filter { it.isNotBlank() }.map(::parseLine).toList()

    private fun toMessage(kind: String, o: JsonObject): TazelMessage? = when (kind) {
        "status" -> TazelMessage.Status(o.required("text"))

        "action" -> TazelMessage.Action(
            o.int("done") ?: 0,
            o.int("total") ?: 0,
            o.required("description"),
            o.string("output"),
        )

        "action-failed" -> TazelMessage.ActionFailed(
            o.required("description"),
            o.strings("command"),
            o.string("output"),
        )

        "error" -> TazelMessage.Error(o.string("code"), o.required("message"), o.string("help"))

        "diagnostic" -> TazelMessage.Diagnostic(
            code = o.string("code"),
            message = o.required("message"),
            file = o.string("file"),
            line = o.int("line"),
            column = o.int("column"),
            width = o.int("width"),
            label = o.string("label"),
            help = o.string("help"),
        )

        "warning" -> TazelMessage.Warning(o.required("message"))

        "success" -> TazelMessage.Success(o.required("message"))

        "test" -> TazelMessage.Test(o.required("label"), TestStatus.of(o.string("status")), o.double("seconds"))

        "test-summary" -> TazelMessage.TestSummary(o.int("passed") ?: 0, o.int("failed") ?: 0, o.int("total") ?: 0)

        "test-log" -> TazelMessage.TestLog(o.required("label"), o.string("log") ?: "")

        "output" -> TazelMessage.Output(o.required("text"))

        "table" -> TazelMessage.Table(o.strings("columns"), o.rows("rows"))

        else -> null
    }

    private class WrongFieldException : RuntimeException() {
        override fun fillInStackTrace(): Throwable = this
    }

    private fun JsonObject.required(name: String): String = string(name) ?: throw WrongFieldException()

    private fun JsonObject.string(name: String): String? {
        val value: JsonElement = get(name) ?: return null
        if (value.isJsonNull) return null
        if (value !is JsonPrimitive || !value.isString) throw WrongFieldException()
        return value.asString
    }

    private fun JsonObject.number(name: String): Number? {
        val value: JsonElement = get(name) ?: return null
        if (value.isJsonNull) return null
        if (value !is JsonPrimitive || !value.isNumber) throw WrongFieldException()
        return value.asNumber
    }

    private fun JsonObject.int(name: String): Int? {
        val number = number(name) ?: return null
        val asDouble = number.toDouble()
        if (asDouble.isNaN() || asDouble < Int.MIN_VALUE || asDouble > Int.MAX_VALUE) throw WrongFieldException()
        return asDouble.toInt()
    }

    private fun JsonObject.double(name: String): Double? = number(name)?.toDouble()

    private fun JsonObject.strings(name: String): List<String> {
        val value: JsonElement = get(name) ?: return emptyList()
        if (value.isJsonNull) return emptyList()
        if (value !is JsonArray) throw WrongFieldException()
        return value.map { item ->
            if (item !is JsonPrimitive || !item.isString) throw WrongFieldException()
            item.asString
        }
    }

    private fun JsonObject.rows(name: String): List<List<String>> {
        val value: JsonElement = get(name) ?: return emptyList()
        if (value.isJsonNull) return emptyList()
        if (value !is JsonArray) throw WrongFieldException()
        return value.map { row ->
            if (row !is JsonArray) throw WrongFieldException()
            row.map { cell -> if (cell is JsonPrimitive) cell.asString else throw WrongFieldException() }
        }
    }
}
