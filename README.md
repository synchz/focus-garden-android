# Focus Garden

An offline-first Android app that turns completed focus sessions into a growing virtual garden.

## Status

Bootstrap only. This repository currently holds documentation, licensing and ignore rules. There is no Android code yet: no Gradle project, no modules, no screens. Everything under "Planned" below is planned, not done.

## Planned features

The app has three screens:

- **Focus**: a timer for a focus session.
- **Garden**: one plant for each completed session.
- **History**: the list of sessions, totals, and a seven-day chart.

The app is fully offline. It has no network access, no backend and no accounts.

## Stack baseline

- Kotlin and Jetpack Compose
- Application ID `org.synchz.focusgarden`
- Min SDK 26, target SDK 36, compile SDK 36
- JDK 17
- CI on GitHub Actions (to be added in a later PR)

The module structure is not decided yet. It will be recorded in `docs/architecture/001-architecture-decision.md`, which the architecture PR adds.

## How it is built

Focus Garden is the public demonstration app for [android-agent-toolkit](https://github.com/synchz/android-agent-toolkit), a Claude Code plugin with Android skills and agents. The app is developed with that toolkit, and each step leaves an evidence record of what was and was not verified.

- Toolkit revision: commit `527d975bc0565fdd946471d99635b95b1227117a` (develop branch, version 0.1.0-alpha.1).
- Install method: a local plugin, installed at local scope from a clean clone of the toolkit pinned to that commit. The steps are in the toolkit's `docs/installation.md`.
- The toolkit clone is treated as a versioned dependency. It moves to a new revision only deliberately, and the revision recorded in `CLAUDE.md` is then updated.

## Branch flow

- Feature and fix branches start from `beta` and merge into `beta` by pull request.
- `beta` merges into `develop` by pull request.
- `develop` merges into `main` only after a physical-device test passes and the maintainer approves.
- `main` is the stable default branch.

See [CONTRIBUTING.md](CONTRIBUTING.md) for the details.

## Verification

Every PR adds a record under [docs/verification/](docs/verification/). Records state the command, the exit code and the result of each check, and say "not run" when a check did not run.

## License

Apache License 2.0. See [LICENSE](LICENSE).
