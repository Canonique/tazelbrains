// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.protocol

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive

/** A place in a project file: [file] relative to the module root, [line] 1-based. */
data class SourceLocation(val file: String, val line: Int) {
    companion object {
        private val shape = Regex("""^(.+?):(\d+)$""")

        /** Parses `lib/BUILD.csx:2`, the `location` Tazel prints; null for anything else. */
        fun parse(text: String?): SourceLocation? {
            val match = shape.matchEntire(text ?: return null) ?: return null
            val line = match.groupValues[2].toIntOrNull()?.takeIf { it > 0 } ?: return null
            return SourceLocation(match.groupValues[1], line)
        }
    }
}

/**
 * A target of the module, from `tazel query --output streamed-jsonproto`: one JSON object per line,
 * `{"kind":"CC.Executable","label":"//:hello","location":"BUILD.csx:2","configuration":null,"dependencies":[...]}`.
 */
data class TazelTarget(
    val label: Label,
    val kind: String,
    val location: SourceLocation?,
    val dependencies: List<String>,
    /** Sources of the target, when the workspace description gives them (docs/tazel-contract.md); else empty. */
    val sources: List<String> = emptyList(),
) {
    /** The family before the dot (`CC`, `Zig`, `ObjectiveC`, ...). */
    val family: String get() = kind.substringBefore('.', "")

    /** Whether `tazel test` runs it: its kind ends in `.Test`. */
    val isTest: Boolean get() = kind.endsWith(".Test")

    /** Whether `tazel run` takes it: an executable (TargetSelection.md: `tazel run` takes exactly one bin target). */
    val isExecutable: Boolean get() = kind.endsWith(".Executable")
}

/** Reads the output of `tazel query --output streamed-jsonproto`. */
object QueryTargets {
    /**
     * The targets in [lines]: each line is either the record itself or, with `--message-format=jsonl`, an `output`
     * message whose `text` is the record. Lines that are not records are skipped; [onSkipped] hears of them.
     */
    fun parse(lines: Sequence<String>, onSkipped: (String) -> Unit = {}): List<TazelTarget> {
        val targets = ArrayList<TazelTarget>()
        for (line in lines) {
            if (line.isBlank()) continue
            val record = when (val message = JsonlParser.parseLine(line)) {
                is TazelMessage.Output -> message.text
                is TazelMessage.Unknown -> line
                is TazelMessage.Text -> line
                else -> null
            }
            val target = record?.let(::parseRecord)
            if (target != null) targets += target else onSkipped(line)
        }
        return targets.sortedBy { it.label.toString() }
    }

    /** One record, or null when it is not one. */
    fun parseRecord(record: String): TazelTarget? {
        if (record.length > JsonlParser.MAX_LINE_CHARS) return null
        val o = try {
            JsonParser.parseString(record) as? JsonObject
        } catch (_: JsonParseException) {
            null
        } catch (_: StackOverflowError) {
            null
        } ?: return null

        val label = o.text("label")?.let(Label::parse) ?: return null
        val kind = o.text("kind") ?: return null
        val dependencies = (o.get("dependencies") as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.asString }
            .orEmpty()
        val sources = (o.get("sources") as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.asString }
            .orEmpty()
        return TazelTarget(label, kind, SourceLocation.parse(o.text("location")), dependencies, sources)
    }

    private fun JsonObject.text(name: String): String? =
        (get(name) as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.asString
}
