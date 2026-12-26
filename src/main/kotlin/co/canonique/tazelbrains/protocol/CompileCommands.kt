// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.protocol

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import java.nio.file.InvalidPathException
import java.nio.file.Path

/**
 * One entry of a JSON compilation database (`compile_commands.json`), as `tazel ide compdb` writes it:
 * `{"directory": "<module root>", "file": "lib/util.c", "arguments": [...], "output": "..."}`.
 */
data class CompileCommand(val directory: String, val file: String, val arguments: List<String>, val output: String?) {
    /** The source file as an absolute path, or null when the entry's paths are not valid on this host. */
    fun resolvedFile(): Path? = try {
        Path.of(directory).resolve(file).normalize()
    } catch (_: InvalidPathException) {
        null
    }

    /** The include directories (`-I`, `-isystem`, `-iquote`, `-idirafter`, `/I`), in order, as written. */
    fun includeDirectories(): List<String> = optionValues(listOf("-I", "-isystem", "-iquote", "-idirafter", "/I"))

    /** The preprocessor definitions (`-D`, `/D`), in order, as written (`NAME` or `NAME=VALUE`). */
    fun definitions(): List<String> = optionValues(listOf("-D", "/D"))

    private fun optionValues(prefixes: List<String>): List<String> {
        val values = ArrayList<String>()
        var index = 1
        while (index < arguments.size) {
            val argument = arguments[index]
            val prefix = prefixes.firstOrNull { argument.startsWith(it) }
            if (prefix != null) {
                if (argument.length > prefix.length) {
                    values += argument.substring(prefix.length)
                } else if (index + 1 < arguments.size) {
                    values += arguments[index + 1]
                    index++
                }
            }
            index++
        }
        return values
    }
}

/** Reads a JSON compilation database. */
object CompileCommands {
    /** The largest database read: 64 Mi characters. A larger one is refused, not truncated. */
    const val MAX_CHARS: Long = 64L * 1024 * 1024

    /**
     * The entries of [json]. An entry without `directory` or `file`, or without either `arguments` or `command`, is
     * skipped; a document that is not a JSON array is an [IllegalArgumentException].
     */
    fun parse(json: String): List<CompileCommand> {
        require(json.length <= MAX_CHARS) { "compile_commands.json is larger than $MAX_CHARS characters" }
        val root = try {
            JsonParser.parseString(json)
        } catch (error: JsonParseException) {
            throw IllegalArgumentException("compile_commands.json is not valid JSON: ${error.message}", error)
        } catch (error: StackOverflowError) {
            throw IllegalArgumentException("compile_commands.json nests too deeply", error)
        }
        require(root is JsonArray) { "compile_commands.json is not a JSON array" }

        return root.mapNotNull { element ->
            val o = element as? JsonObject ?: return@mapNotNull null
            val directory = o.text("directory") ?: return@mapNotNull null
            val file = o.text("file") ?: return@mapNotNull null
            val arguments = (o.get("arguments") as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.asString }
                ?: o.text("command")?.let(::splitCommand)
                ?: return@mapNotNull null
            if (arguments.isEmpty()) return@mapNotNull null
            CompileCommand(directory, file, arguments, o.text("output"))
        }
    }

    /**
     * Splits the `command` form of an entry as a POSIX shell would split a simple command: whitespace separates,
     * single quotes keep everything, double quotes keep everything but `\"` and `\\`, a backslash escapes the next
     * character. Variables and globs are not expanded.
     */
    fun splitCommand(command: String): List<String> {
        val words = ArrayList<String>()
        val word = StringBuilder()
        var inWord = false
        var index = 0
        while (index < command.length) {
            val c = command[index]
            when {
                c == '\'' -> {
                    inWord = true
                    val end = command.indexOf('\'', index + 1).let { if (it < 0) command.length else it }
                    word.append(command, index + 1, end)
                    index = end
                }

                c == '"' -> {
                    inWord = true
                    index++
                    while (index < command.length && command[index] != '"') {
                        if (command[index] == '\\' && index + 1 < command.length &&
                            command[index + 1] in "\"\\$`"
                        ) {
                            index++
                        }
                        word.append(command[index])
                        index++
                    }
                }

                c == '\\' && index + 1 < command.length -> {
                    inWord = true
                    word.append(command[index + 1])
                    index++
                }

                c.isWhitespace() -> {
                    if (inWord) {
                        words += word.toString()
                        word.setLength(0)
                        inWord = false
                    }
                }

                else -> {
                    inWord = true
                    word.append(c)
                }
            }
            index++
        }
        if (inWord) words += word.toString()
        return words
    }

    private fun JsonObject.text(name: String): String? =
        (get(name) as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.asString
}
