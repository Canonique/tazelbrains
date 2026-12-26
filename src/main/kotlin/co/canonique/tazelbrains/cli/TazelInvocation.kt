// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.cli

import co.canonique.tazelbrains.protocol.Label

/** The commands of Tazel that run configurations can run. */
enum class TazelCommand(val word: String) {
    BUILD("build"),
    TEST("test"),
    RUN("run"),
    COVERAGE("coverage"),
    ;

    /** Whether it prints test results. */
    val runsTests: Boolean get() = this == TEST || this == COVERAGE

    companion object {
        fun of(word: String?): TazelCommand = entries.firstOrNull { it.word == word } ?: BUILD
    }
}

/**
 * The arguments of one `tazel` command line, always with `--message-format` first so the plugin knows what it reads
 * (Tazel accepts global options anywhere before `--`). They are an argument list and never pass through a shell.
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
    val quiet: Boolean = false,
) {
    init {
        require(command.isNotEmpty()) { "a Tazel command line needs a command" }
        targets.forEach {
            require(Label.isSafeTargetArgument(it)) { "'$it' is not a target: it would be read as an option" }
        }
        mode?.let { require(it in MODES) { "--mode takes debug or release, not '$it'" } }
        platform?.let { require(isPlatform(it)) { "'$it' is not a platform name" } }
        require(extraArguments.none(::isForbiddenExtraArgument)) {
            "'--' and --message-format cannot be extra arguments"
        }
    }

    /** The arguments after the executable. */
    fun toArguments(): List<String> = buildList {
        add("--message-format=$messageFormat")
        if (quiet) add("--quiet")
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

        // A built-in name (linux-amd64), a short name of MODULE.csx, or the label of a platform (//platforms:board).
        // It is passed as --platform=<value>, one argument, so it can never be read as another option.
        private val PLATFORM = Regex("""[A-Za-z0-9_@/:.+\-]+""")

        /** Whether [text] can name a platform. */
        fun isPlatform(text: String): Boolean = PLATFORM.matches(text) && !text.startsWith("-")

        /** Extra arguments that would break how the plugin reads Tazel. */
        fun isForbiddenExtraArgument(argument: String): Boolean =
            argument == "--" || argument == "--message-format" || argument.startsWith("--message-format=") ||
                argument.startsWith("--message-format:")

        /** `tazel query --output streamed-jsonproto <expression>`. */
        fun query(expression: String = "//..."): TazelInvocation =
            TazelInvocation(listOf("query", "--output", "streamed-jsonproto"), targets = listOf(expression))

        /** `tazel ide compdb --output <output>`. */
        fun compdb(output: String): TazelInvocation = TazelInvocation(listOf("ide", "compdb", "--output", output))

        /** `tazel version -o json`; `version` has its own output and ignores the message format. */
        fun version(): TazelInvocation = TazelInvocation(listOf("version", "-o", "json"))

        /** The command of a run configuration on its targets, with structured messages. */
        fun forCommand(
            command: TazelCommand,
            targets: List<String>,
            mode: String?,
            platform: String?,
            extraArguments: List<String>,
        ): TazelInvocation = TazelInvocation(
            command = listOf(command.word),
            targets = targets,
            mode = mode,
            platform = platform,
            extraArguments = extraArguments,
        )

        /**
         * `tazel run <target>` as its program is run after a build: quiet and in plain text, so that what the program
         * prints comes through unchanged.
         */
        fun runProgram(
            target: String,
            mode: String?,
            platform: String?,
            extraArguments: List<String>,
            programArguments: List<String>,
        ): TazelInvocation = TazelInvocation(
            command = listOf(TazelCommand.RUN.word),
            targets = listOf(target),
            mode = mode,
            platform = platform,
            extraArguments = extraArguments,
            programArguments = programArguments,
            messageFormat = "script-friendly-stdio",
            quiet = true,
        )
    }
}
