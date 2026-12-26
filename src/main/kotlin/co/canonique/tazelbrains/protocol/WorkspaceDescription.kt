// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.protocol

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive

/** The configuration a workspace description was planned for. */
data class WorkspaceConfiguration(val platform: String?, val mode: String?, val outputDirectory: String?)

/**
 * What `tazel ide workspace` (proposed, docs/tazel-contract.md §2) prints: the targets of the module with their
 * sources and the compile command of every C-family source, labelled, in one document. Tazel 0.6.0 does not have it;
 * the plugin then builds the same model from `tazel query` and `tazel ide compdb`.
 */
data class WorkspaceDescription(
    val tazelVersion: String?,
    val moduleRoot: String,
    val configuration: WorkspaceConfiguration,
    val projectFiles: List<String>,
    val targets: List<TazelTarget>,
    val compileCommands: List<LabelledCompileCommand>,
) {
    companion object {
        /** The schema version this plugin reads. */
        const val SCHEMA_VERSION: Int = 1

        /** Parses the document (or a JSONL stream carrying it as `output`); [IllegalArgumentException] otherwise. */
        fun parse(text: String): WorkspaceDescription {
            val document = ScriptOptions.unwrapOutput(text)
            require(document.length <= CompileCommands.MAX_CHARS) { "the workspace description is too large" }
            val o = try {
                JsonParser.parseString(document) as? JsonObject
            } catch (error: JsonParseException) {
                throw IllegalArgumentException("the workspace description is not valid JSON: ${error.message}", error)
            } catch (error: StackOverflowError) {
                throw IllegalArgumentException("the workspace description nests too deeply", error)
            } ?: throw IllegalArgumentException("the workspace description is not a JSON object")

            val schema = (o.get("schemaVersion") as? JsonPrimitive)?.takeIf(JsonPrimitive::isNumber)?.asInt
            require(schema == SCHEMA_VERSION) { "a workspace description of schema $schema, not $SCHEMA_VERSION" }
            val root = o.text("moduleRoot") ?: throw IllegalArgumentException("the workspace description has no moduleRoot")

            val configuration = (o.get("configuration") as? JsonObject).let { c ->
                WorkspaceConfiguration(c?.text("platform"), c?.text("mode"), c?.text("outputDirectory"))
            }
            val targets = (o.get("targets") as? JsonArray).orEmpty().mapNotNull { element ->
                (element as? JsonObject)?.let { QueryTargets.parseRecord(it.toString()) }
            }.sortedBy { it.label.toString() }

            // The compile commands carry the label of their target, which compile_commands.json cannot.
            val commands = (o.get("compileCommands") as? JsonArray).orEmpty().mapNotNull { element ->
                val entry = element as? JsonObject ?: return@mapNotNull null
                val parsed = CompileCommands.parse(JsonArray().also { it.add(entry) }.toString()).firstOrNull()
                    ?: return@mapNotNull null
                LabelledCompileCommand(parsed, entry.text("label")?.let(Label::parse), entry.text("language"))
            }

            return WorkspaceDescription(
                tazelVersion = o.text("tazelVersion"),
                moduleRoot = root,
                configuration = configuration,
                projectFiles = o.texts("projectFiles"),
                targets = targets,
                compileCommands = commands,
            )
        }

        private fun JsonArray?.orEmpty(): List<com.google.gson.JsonElement> = this?.toList() ?: emptyList()

        private fun JsonObject.text(name: String): String? =
            (get(name) as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.asString

        private fun JsonObject.texts(name: String): List<String> =
            (get(name) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.asString }.orEmpty()
    }
}

/** A compile command with the target it belongs to, when known, and its language (`c`, `c++`, `objective-c`, ...). */
data class LabelledCompileCommand(val command: CompileCommand, val label: Label?, val language: String?)
