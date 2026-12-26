// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.cli

import co.canonique.tazelbrains.protocol.Label

/** The commands of Tazel that run configurations can run. */
enum class TazelCommand(val word: String, val takesProgramArguments: Boolean) {
    BUILD("build", false),
    TEST("test", false),
    RUN("run", true),
    COVERAGE("coverage", false),
    ;

    companion object {
        fun of(word: String?): TazelCommand = entries.firstOrNull { it.word == word } ?: BUILD
    }
}

/**
 * The arguments of one `tazel` command line, always with `--message-format=jsonl` first so the plugin reads
 * structured messages (CLI.md "Message format"; Tazel accepts global options anywhere before `--`).
 *
 * Targets are checked with [Label.isSafeTargetArgument]: a target that starts with `-` would be read as an option,
 * so it is refused here and belongs in [extraArguments], which the user writes as options on purpose.
 */
data class TazelInvocation(
    val command: List<String>,
    val targets: List<String> = emptyList(),
    val mode: String? = null,
    val platform: String? = null,
    val extraArguments: List<String> = emptyList(),
    val programArguments: List<String> = emptyList(),
    val messageFormat: String = "jsonl",
) {
    init {
        require(command.isNotEmpty()) { "a Tazel command line needs a command" }
        targets.forEach { require(Label.isSafeTargetArgument(it)) { "'$it' is not a target: it would be read as an option" } }
        mode?.let { require(it in MODES) { "--mode takes debug or release, not '$it'" } }
        platform?.let { require(PLATFORM.matches(it)) { "'$it' is not a platform name" } }
    }

    /** The arguments after the executable. */
    fun toArguments(): List<String> = buildList {
        add("--message-format=$messageFormat")
        addAll(command)
        addAll(targets)
        mode?.let { add("--mode=$it") }
        platform?.let { add("--platform=$it") }
        addAll(extraArguments)
        if (programArguments.isNotEmpty()) {
            add("--")
            addAll(programArguments)
        }
    }

    companion object {
        val MODES = setOf("debug", "release")
        private val PLATFORM = Regex("""[a-z0-9][a-z0-9_\-]*""")

        /** `tazel query --output streamed-jsonproto <expression>`. */
        fun query(expression: String = "//..."): TazelInvocation =
            TazelInvocation(listOf("query", "--output", "streamed-jsonproto"), targets = listOf(expression))

        /** `tazel ide compdb -o <output> [--mode] [--platform]`. */
        fun compdb(output: String, mode: String?, platform: String?): TazelInvocation =
            TazelInvocation(listOf("ide", "compdb", "--output", output), mode = mode, platform = platform)

        /** `tazel ide workspace` (proposed, docs/tazel-contract.md §2). */
        fun workspace(mode: String?, platform: String?): TazelInvocation =
            TazelInvocation(listOf("ide", "workspace"), mode = mode, platform = platform)

        /** `tazel ide script-options <file>` (proposed, docs/tazel-contract.md §3). */
        fun scriptOptions(file: String): TazelInvocation =
            TazelInvocation(listOf("ide", "script-options", file))

        /** `tazel version -o json`; `version` has its own output and ignores the message format. */
        fun version(): TazelInvocation = TazelInvocation(listOf("version", "-o", "json"))

        /** `tazel <command> [targets...]` for a run configuration. */
        fun forCommand(
            command: TazelCommand,
            targets: List<String>,
            mode: String?,
            platform: String?,
            extraArguments: List<String>,
            programArguments: List<String>,
        ): TazelInvocation = TazelInvocation(
            command = listOf(command.word),
            targets = targets,
            mode = mode,
            platform = platform,
            extraArguments = extraArguments,
            programArguments = if (command.takesProgramArguments) programArguments else emptyList(),
        )
    }
}
