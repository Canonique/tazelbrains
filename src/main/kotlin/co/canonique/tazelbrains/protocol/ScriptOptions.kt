// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.protocol

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive

/** The type whose members a script sees as globals: the assembly that holds it and its full name. */
data class GlobalsType(val assemblyPath: String, val typeName: String)

/**
 * What Tazel compiles one project file (`MODULE.csx`, `BUILD.csx`, `toolchains/BUILD.csx`) with: references, imports
 * and a globals type, plugins included, as the `roslyn/scriptOptions` notification carries them.
 *
 * Tazel 0.8 has no command that prints this, and nothing in the plugin asks for it yet. It is kept for the C# support
 * of a later release, which will use the Canonique C# Language Server.
 */
data class ScriptOptions(
    val file: String,
    val kind: String?,
    val languageVersion: String?,
    val references: List<String>,
    val imports: List<String>,
    val globalsType: GlobalsType?,
    val fingerprint: String?,
) {
    /** The parameters of the `roslyn/scriptOptions` notification for [documentUri]. */
    fun toNotificationParams(documentUri: String): JsonObject {
        val options = JsonObject()
        options.add("metadataReferences", JsonArray().also { array -> references.forEach(array::add) })
        options.add("imports", JsonArray().also { array -> imports.forEach(array::add) })
        globalsType?.let {
            options.add(
                "globalsType",
                JsonObject().apply {
                    addProperty("assemblyPath", it.assemblyPath)
                    addProperty("typeName", it.typeName)
                },
            )
        }
        languageVersion?.let { options.addProperty("languageVersion", it) }

        return JsonObject().apply {
            add("textDocument", JsonObject().apply { addProperty("uri", documentUri) })
            add("options", options)
        }
    }

    companion object {
        /** The schema version this plugin reads; a document of another major version is refused. */
        const val SCHEMA_VERSION: Int = 1

        /**
         * Parses the JSON document; [text] may also be a `--message-format=jsonl` stream whose `output` message
         * carries it. Throws [IllegalArgumentException] when it is not a document of [SCHEMA_VERSION].
         */
        fun parse(text: String): ScriptOptions {
            val document = unwrapOutput(text)
            val o = try {
                JsonParser.parseString(document) as? JsonObject
            } catch (error: JsonParseException) {
                throw IllegalArgumentException("script options are not valid JSON: ${error.message}", error)
            } catch (error: StackOverflowError) {
                throw IllegalArgumentException("script options nest too deeply", error)
            } ?: throw IllegalArgumentException("script options are not a JSON object")

            val schema = (o.get("schemaVersion") as? JsonPrimitive)?.takeIf(JsonPrimitive::isNumber)?.asInt
            require(schema == SCHEMA_VERSION) { "script options of schema $schema, not $SCHEMA_VERSION" }

            val file = o.text("file") ?: throw IllegalArgumentException("script options without a file")
            val globals = (o.get("globalsType") as? JsonObject)?.let { g ->
                val assembly = g.text("assemblyPath")
                val type = g.text("typeName")
                if (assembly != null && type != null) GlobalsType(assembly, type) else null
            }
            return ScriptOptions(
                file = file,
                kind = o.text("kind"),
                languageVersion = o.text("languageVersion"),
                references = o.texts("references"),
                imports = o.texts("imports"),
                globalsType = globals,
                fingerprint = o.text("fingerprint"),
            )
        }

        /** The JSON document of [text], from the first `output` message when [text] is a JSONL stream. */
        internal fun unwrapOutput(text: String): String {
            val messages = JsonlParser.parseAll(text)
            val output = messages.firstNotNullOfOrNull { (it as? TazelMessage.Output)?.text }
            if (output != null) return output
            val error = messages.firstNotNullOfOrNull { it as? TazelMessage.Error }
            if (error != null) throw IllegalArgumentException("tazel: ${error.code ?: "error"}: ${error.message}")
            return text.trim()
        }

        private fun JsonObject.text(name: String): String? =
            (get(name) as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.asString

        private fun JsonObject.texts(name: String): List<String> = (get(name) as? JsonArray)?.mapNotNull {
            (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.asString
        }.orEmpty()
    }
}
