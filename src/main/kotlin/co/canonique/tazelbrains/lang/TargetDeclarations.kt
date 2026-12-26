// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.lang

/**
 * A target declaration found in the text of a `BUILD.csx`: `CC.Executable("hello", new() { ... })`.
 * [nameStart]/[nameEnd] cover the string literal of the name, quotes included.
 */
data class TargetDeclaration(
    val family: String,
    val kind: String,
    val name: String,
    val nameStart: Int,
    val nameEnd: Int,
) {
    /** `CC.Executable`, the kind as `tazel query` prints it. */
    val qualifiedKind: String get() = "$family.$kind"

    val isTest: Boolean get() = kind == "Test"

    val isExecutable: Boolean get() = kind == "Executable"
}

/**
 * Finds target declarations by their tokens: an identifier, `.`, a kind, `(`, then a plain string literal. It does
 * not evaluate C#: a name built at run time, or a declaration through a helper, is not found here; the synced model
 * (`tazel query`) covers those, and the plugin prefers it when it has it.
 */
object TargetDeclarations {
    /** The kinds of the DSL (BUILD.csx): CC, ObjectiveC and Zig targets, and Zig modules. */
    val KINDS: Set<String> = setOf("StaticLibrary", "SharedLibrary", "Executable", "Test", "Module")

    /** Every declaration in [text], in order. */
    fun find(text: CharSequence): List<TargetDeclaration> {
        val tokens = CSharpScanner(text).tokens().filter {
            it.first != CsToken.WHITE_SPACE && it.first != CsToken.LINE_COMMENT && it.first != CsToken.BLOCK_COMMENT
        }
        val found = ArrayList<TargetDeclaration>()
        for (index in 0 until tokens.size - 4) {
            val (familyKind, familyStart, familyEnd) = tokens[index]
            if (familyKind != CsToken.IDENTIFIER) continue
            if (index > 0 && tokens[index - 1].first == CsToken.DOT) continue // part of a longer member access
            if (tokens[index + 1].first != CsToken.DOT) continue
            val kindToken = tokens[index + 2]
            if (kindToken.first != CsToken.IDENTIFIER) continue
            val kind = text.substring(kindToken.second, kindToken.third)
            if (kind !in KINDS) continue
            if (tokens[index + 3].first != CsToken.LPAREN) continue
            val nameToken = tokens[index + 4]
            if (nameToken.first != CsToken.STRING) continue
            val name = plainStringValue(text.substring(nameToken.second, nameToken.third)) ?: continue
            found +=
                TargetDeclaration(text.substring(familyStart, familyEnd), kind, name, nameToken.second, nameToken.third)
        }
        return found
    }

    /** The declaration whose name literal covers [offset], or null. */
    fun at(text: CharSequence, offset: Int): TargetDeclaration? =
        find(text).firstOrNull { offset >= it.nameStart && offset < it.nameEnd }

    /** The value of a regular string literal without escapes or interpolation, or null for anything else. */
    internal fun plainStringValue(literal: String): String? {
        if (literal.length < 2 || literal.first() != '"' || literal.last() != '"') return null
        val value = literal.substring(1, literal.length - 1)
        return value.takeIf { it.isNotEmpty() && it.none { c -> c == '\\' || c == '"' || c == '{' || c == '\n' } }
    }
}
