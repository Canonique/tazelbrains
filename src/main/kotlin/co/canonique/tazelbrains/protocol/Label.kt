// SPDX-FileCopyrightText: 2026 Progmasoft <support@progmasoft.com>
// SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co>
// SPDX-License-Identifier: MIT

package co.canonique.tazelbrains.protocol

/**
 * A Tazel label, as in Bazel: `//dir:name`, `//:name`, `@repo//dir:name`; `//dir` names the
 * target `dir`'s last segment. The plugin only builds labels for the main module, from the place of a `BUILD.csx`,
 * and reads the canonical labels Tazel prints; patterns (`//...`) are not labels.
 */
data class Label(val repository: String?, val packagePath: String, val name: String) {
    /** The canonical text: `//pkg:name` or `@repo//pkg:name`. */
    override fun toString(): String = buildString {
        if (repository != null) append('@').append(repository)
        append("//").append(packagePath).append(':').append(name)
    }

    /** `//pkg` or `@repo//pkg`, the package of the label. */
    val packageLabel: String get() = (if (repository != null) "@$repository" else "") + "//" + packagePath

    companion object {
        private val namePart = Regex("""[A-Za-z0-9_.+=,@~\-]+(?:/[A-Za-z0-9_.+=,@~\-]+)*""")
        private val packagePart = Regex("""(?:[A-Za-z0-9_.+=,@~\-]+(?:/[A-Za-z0-9_.+=,@~\-]+)*)?""")
        private val repositoryPart = Regex("""[A-Za-z0-9_.\-]+""")

        /** Parses a canonical label; null when [text] is not one (a pattern, a relative `:name`, garbage). */
        fun parse(text: String): Label? {
            var rest = text.trim()
            var repository: String? = null
            if (rest.startsWith("@")) {
                val slashes = rest.indexOf("//")
                if (slashes < 0) return null
                repository = rest.substring(1, slashes)
                if (!repositoryPart.matches(repository)) return null
                rest = rest.substring(slashes)
            }
            if (!rest.startsWith("//")) return null
            rest = rest.substring(2)
            if (rest.contains("...")) return null

            val colon = rest.indexOf(':')
            val packagePath: String
            val name: String
            if (colon < 0) {
                packagePath = rest
                name = rest.substringAfterLast('/')
            } else {
                packagePath = rest.substring(0, colon)
                name = rest.substring(colon + 1)
            }
            if (!packagePart.matches(packagePath) || packagePath.endsWith("/")) return null
            if (name.isEmpty() || !namePart.matches(name)) return null
            return Label(repository, packagePath, name)
        }

        /**
         * The package of a `BUILD.csx` at [relativeDirectory] (with `/` separators, relative to the module root;
         * empty for the root), or null when the directory cannot be a package.
         */
        fun packageOf(relativeDirectory: String): String? {
            val normalized = relativeDirectory.replace('\\', '/').trim('/')
            return if (packagePart.matches(normalized) &&
                !normalized.split('/').any { it == "." || it == ".." }
            ) {
                normalized
            } else {
                null
            }
        }

        /**
         * Whether [text] may be passed to Tazel as a target or pattern argument without being read as an option:
         * a label, a pattern (`//...`, `//dir/...`, `:name`), or a query expression is fine; anything that starts
         * with `-` is not.
         */
        fun isSafeTargetArgument(text: String): Boolean = text.isNotBlank() && !text.trimStart().startsWith("-")
    }
}
