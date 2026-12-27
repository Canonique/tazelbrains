<!-- SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co> -->
<!-- SPDX-License-Identifier: MIT -->

# Development

## Requirements

- JDK 25.
- About 10 GB of free disk for Gradle's caches, and about 10 GB more to verify against CLion: the platforms are large.
- For the two tests against the real program: `tazel` on `PATH` and a C compiler. Without `tazel` they are not run.

The Gradle wrapper downloads Gradle. The platform to build against is `platformVersion` in `gradle.properties`;
`pluginSinceBuild` is the oldest build the plugin declares.

## Commands

| Command | Does |
| --- | --- |
| `./gradlew buildPlugin` | Writes the plugin's ZIP to `build/distributions/`. |
| `./gradlew test` | Runs the unit and platform tests, headless. |
| `./gradlew koverLog koverXmlReport` | Prints the line coverage and writes `build/reports/kover/report.xml`. |
| `./gradlew ktlintCheck` | Checks the code style (`./gradlew ktlintFormat` applies it). |
| `./gradlew verifyPlugin` | Runs the JetBrains Plugin Verifier against the platform. |
| `./gradlew verifyPlugin -PverifyCLion=2026.3.1` | The same, and against CLion. |
| `./gradlew runIde` | Starts a sandbox IDE with the plugin. |
| `./gradlew dokkaGenerate` | Writes the API documentation to `build/dokka/`. |

On a small computer add `--max-workers=2 -Dorg.gradle.jvmargs=-Xmx2g --no-daemon`.

## Trying It in the Sandbox IDE

1. `./gradlew runIde`.
2. Open a directory with a `MODULE.csx`, and trust it.
3. The Tazel tool window is on the right. Settings are under Settings | Tools | Tazel.

The Plugin Verifier reports whether the plugin can be loaded and unloaded without a restart; to try it, enable and
disable TazelBrains on the Plugins page of the sandbox IDE.

## Layout

| Package (below `co.canonique.tazelbrains`) | Holds |
| --- | --- |
| `cli` | Finding and running `tazel`, its command lines and version. |
| `protocol` | Readers of what Tazel and compilers print: messages, labels, targets, problems, the compilation database. |
| `model` | The module root, the workspace model and sync. |
| `lang` | The scanner, lexer and highlighting of project files; the lexers and editing support of the text files. |
| `editor` | Folding, target declarations, gutter icons and the check of the text files. |
| `run` | Run configurations, the process handler, the test view. |
| `build` | Reporting to the Build and Sync windows. |
| `ui` | The tool window and its actions. |
| `settings` | Settings and their page. |

Rules the code keeps:

- Every command of Tazel on a module goes through `TazelCli.run` or checks `TazelTrust` first.
- Commands are argument lists, never a shell command line.
- What a process prints and what a project names is untrusted: its size is bounded, and network paths are not opened.
- Texts the user sees are in `messages/TazelBundle.properties`.

## The Text Files

Tazel has three syntaxes: the one of `tazel_options.txt`, `tazel_custom.txt`, `tazel_envs.txt` and the two files of the
Ferme, the one of `tazel_registries.txt`, and the one of `.tazelignore`. Each lexer follows Tazel's parser of its syntax
(`CustomLexer` with `ConfigurationParser` and `ConditionReader`, `RegistryLexer`, `IgnoreFile` with `Gitignore`); when
Tazel's changes, change it too. The lexers have no list of options, and never fail: they cover every character.

`TazelTextCheck` runs one command of Tazel in the directory of the file, always with `--nooptions`:

| File | Command |
| --- | --- |
| `tazel_options.txt` | `options validate --local` |
| `tazel_custom.txt` | `custom-cmds validate --local` |
| `tazel_envs.txt` | `envs validate --local` |
| `tazel_registries.txt` | `log registries` |
| `.tazelignore` | `ignore validate` |

Tazel reads the disk, so a file with unsaved changes has no marks: saving it starts the check. The plugin neither saves
the file for this nor checks a copy, which would not find the files it includes. Only a `diagnostic` that names the file
itself is marked; the plugin ends a run after 20 seconds.

## Tests

Platform tests make a project on disk and use `FakeTazel`, a shell script that answers as Tazel does, so they need a
POSIX system. When Tazel's output changes, check the fake against the real program: `RealTazelTest` and
`RealTazelInTheIdeTest` do that for the commands the plugin runs, and `RealTazelTextFilesTest` for the checks.

Headless tests trust every project. A test of the trust check calls `distrust()` of `TazelPlatformTestCase`.

## Releasing

A release is signed and published by hand; CI does neither.

1. Set `version` in `gradle.properties`, and the date in `CHANGELOG.md` and the change notes in `plugin.xml`.
2. `./gradlew buildPlugin verifyPlugin`.
3. Sign: set `CERTIFICATE_CHAIN`, `PRIVATE_KEY` and `PRIVATE_KEY_PASSWORD`
   ([Plugin Signing](https://plugins.jetbrains.com/docs/intellij/plugin-signing.html)), then `./gradlew signPlugin`.
4. The first upload of a plugin is done by hand on JetBrains Marketplace, where `0.1.0-alpha.1` goes to the channel
   `alpha`. Later versions: set `PUBLISH_TOKEN` and `./gradlew publishPlugin`; the channel comes from the suffix of
   the version.

Users of the alpha channel add `https://plugins.jetbrains.com/plugins/alpha/list` under Settings | Plugins |
Manage Plugin Repositories.
