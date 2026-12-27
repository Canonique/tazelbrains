<!-- SPDX-FileCopyrightText: 2026 Canonique <contact@canonique.co> -->
<!-- SPDX-License-Identifier: MIT -->

# Changelog

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the versions follow
[Semantic Versioning](https://semver.org/).

## [0.1.0-alpha.2] - Unreleased

### Added

- File types, highlighting, commenting, folding, bracket matching and quotes for `tazel_options.txt`,
  `tazel_custom.txt`, `tazel_envs.txt`, `tazel_registries.txt`, `.tazelignore`, `ferme_options.txt` and
  `ferme_worker_options.txt`.
- Mistakes in those files marked at their place when a file is saved, as Tazel reports them, in trusted projects only.
  The files of the Ferme are not checked.

### Changed

- The icon is Tazel's leopard.

### Fixed

- The plugin's file holds its license and the patent grant.

## [0.1.0-alpha.1] - 2026-12-26

### Added

- Highlighting, brace matching, commenting and folding for `MODULE.csx` and `BUILD.csx`.
- Sync of the module's targets and compilation database, in trusted projects only, with an offer to sync again when
  project files change.
- The Tazel tool window, with build, run, test and navigation actions.
- Run configurations for build, test, run and coverage, and gutter icons beside target declarations.
- Compiler, linker and Tazel errors in the Build and Sync windows.
- Test results in the test view, one entry for each test target.
- Settings for the path of `tazel`, the module directory, syncing, further arguments and the compilation database.
