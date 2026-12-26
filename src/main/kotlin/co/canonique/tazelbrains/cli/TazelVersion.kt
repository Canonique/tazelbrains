// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.cli

import co.canonique.tazelbrains.protocol.TazelMessage
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive

/** A version of Tazel, `MAJOR.MINOR.PATCH` with an optional pre-release suffix. */
data class TazelVersion(val major: Int, val minor: Int, val patch: Int, val suffix: String? = null) :
    Comparable<TazelVersion> {
    override fun compareTo(other: TazelVersion): Int = compareValuesBy(
        this,
        other,
        TazelVersion::major,
        TazelVersion::minor,
        TazelVersion::patch,
        // A pre-release comes before its release.
        { if (it.suffix == null) 1 else 0 },
        { it.suffix.orEmpty() },
    )

    override fun toString(): String = "$major.$minor.$patch" + (suffix?.let { "-$it" } ?: "")

    companion object {
        /** The oldest Tazel the plugin accepts. */
        val MINIMUM = TazelVersion(0, 8, 0)

        private val shape = Regex("""^(\d{1,9})\.(\d{1,9})\.(\d{1,9})(?:-([0-9A-Za-z.\-]+))?(?:\+[0-9A-Za-z.\-]+)?$""")

        fun parse(text: String): TazelVersion? {
            val (major, minor, patch, suffix) = shape.matchEntire(text.trim())?.destructured ?: return null
            return TazelVersion(major.toInt(), minor.toInt(), patch.toInt(), suffix.ifEmpty { null })
        }

        /**
         * The version in what `tazel version -o json` printed, as [co.canonique.tazelbrains.protocol.JsonlParser] read
         * it: Tazel 0.8.3 wraps the document in an `output` message when `--message-format=jsonl` is given.
         */
        fun fromMessages(messages: List<TazelMessage>): TazelVersion? = parseJson(
            messages.mapNotNull {
                when (it) {
                    is TazelMessage.Output -> it.text
                    is TazelMessage.Text -> it.text
                    else -> null
                }
            }.joinToString("\n"),
        )

        /** The version in the output of `tazel version -o json`, or null when it is not that. */
        fun parseJson(output: String): TazelVersion? {
            val document = try {
                JsonParser.parseString(output.trim()) as? JsonObject
            } catch (_: JsonParseException) {
                null
            } catch (_: StackOverflowError) {
                null
            } ?: return null
            val version = (document.get("version") as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.asString
            return version?.let(::parse)
        }
    }
}
