<!-- SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co> -->
<!-- SPDX-License-Identifier: MIT -->

# TazelBrains

**Tazel. Now on IntelliJ-based IDEs.**

TazelBrains brings [Tazel](https://github.com/Canonique/tazel), a build system for C, C++, Objective-C and Zig, into the
IDEs that are based on the IntelliJ Platform.

**Alpha.** The first releases are in the channel `alpha` of
[JetBrains Marketplace](https://plugins.jetbrains.com/plugin/37822-tazelbrains).

## Needs

- An IntelliJ-based IDE of build 263 (2026.3) or later.
- Tazel 0.8.0 or later, installed by you. The plugin does not bundle it. It is tested with Tazel 0.8.3 on Linux.
- A trusted project. Project files are C# scripts, so reading them runs code; in an untrusted project the plugin starts
  no `tazel` at all.

## What Works

- **`MODULE.csx` and `BUILD.csx`:** highlighting, brace matching, commenting and folding. Other `.csx` files are left
  alone.
- **Tazel's text files:** `tazel_options.txt`, `tazel_custom.txt`, `tazel_envs.txt`, `tazel_registries.txt`,
  `.tazelignore`, `ferme_options.txt` and `ferme_worker_options.txt`, by name: highlighting, commenting and folding (of
  `.if` ... `.end` too), brackets and quotes. Other `.txt` files stay plain text.
- **Mistakes in the text files:** when a file is saved, Tazel's own check of its kind reads it, and what Tazel reports
  is marked at its place with its help. It runs nothing of the module.
- **Sync:** reads the targets of the module of the nearest `MODULE.csx` when the project opens or when asked, and writes
  `compile_commands.json` (by default in `.tazel/ide/`). When a project file changes, a notification offers to sync.
- **The Tazel tool window:** packages and targets with their kind. A double click opens the declaration; the toolbar and
  the context menu build, run or test the selected target.
- **Run configurations:** build, test, run and coverage, with targets, mode, platform, further arguments and program
  arguments. Icons in the gutter beside target declarations start them.
- **Errors:** compiler, linker and Tazel errors appear in the Build and Sync windows and lead to file, line and column.
- **Tests:** results appear in the IDE's test view.
- **Settings** (Settings | Tools | Tazel): the path of `tazel` (else it is searched for), the module directory, when to
  sync, further arguments, and where the compilation database goes.

## What Does Not Work Yet

- No completion, error checking or navigation inside `MODULE.csx` and `BUILD.csx`.
- No completion or navigation in the text files, such as from `.include` to the file.
- A text file is checked only when saved, and Tazel reports one mistake at a time. The files of the Ferme are not
  checked: Tazel has no command for it.
- `tazel_registries.txt` is checked only where Tazel reads it: beside `MODULE.csx`, or in `$TAZEL_HOME/User/`. A
  mistake in another `.tazelignore` of the module can keep Tazel from reaching the one that is open.
- A file outside the project, such as those in `$TAZEL_HOME`, is checked only if its directory is trusted.
- No debugger.
- The test view has one entry for each test target, not for each test case inside it, and the entries appear when all
  tests have run: Tazel reports them then.
- The plugin does not set up the IDE's own C and C++ code model. A setting writes `compile_commands.json` to the module
  root, where CLion can open it as a compilation database project; this is not tested.
- A gutter icon needs the name written out, as in `CC.Executable("app", ...)`. A target made by a helper or a loop is in
  the tool window, without an icon.
- Tazel's daemon is not used.
- Windows and macOS are not tested.

## Development

See [docs/development.md](docs/development.md) and the [changelog](CHANGELOG.md).

## Security

Report a vulnerability through [GitHub's private reporting](https://github.com/Canonique/tazelbrains/security/advisories/new),
not in an issue.

## License

TazelBrains is licensed under the [MIT License](LICENSE.txt), with the [Canonique Patent Grant](PATENTS.md).
