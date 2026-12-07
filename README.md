# Focus Garden

An offline-first Android app that turns completed focus sessions into a growing virtual garden.

## Status

Early development. The project builds as four Gradle modules and the Focus screen works on an in-memory repository. Garden and History do not exist yet. Sessions are kept in memory only, so they are lost when the app process ends.

Each step is recorded in [docs/verification/](docs/verification/), which says what was checked, how, and what was not run. No check has been run on a physical device.

## What works today

The Focus screen:

- Choose a session length from the presets (1, 15, 25 and 50 minutes).
- Start, pause and resume a session.
- Cancel a session. A confirmation dialog asks first, with "Keep going" and "Discard session".
- A session that runs to its full length is completed exactly once. If the time runs out while the app is in the background, the completion is recorded when the app returns to the foreground.
- Only one session can be active at a time.
- The screen survives rotation and activity recreation, and has a landscape layout.
- Time is measured with a monotonic clock (`SystemClock.elapsedRealtime()`), not wall-clock time.

## Planned, not built yet

- Room persistence and recovery after process death (the next step).
- UI polish, font scale handling and a launcher icon.
- Garden screen: one plant for each completed session.
- History screen: the list of sessions, totals, and a seven-day chart.
- Release build and a physical-device test.

The app is fully offline. It has no network access, no backend and no accounts.

## Modules

| Module | Kind | Responsibility |
|---|---|---|
| `:app` | Android application | Application class, single activity, theme, Hilt bindings (`di/DataModule.kt`), the `SystemClock.elapsedRealtime()` clock |
| `:feature:focus` | Android library | Focus screen, `FocusViewModel`, `FocusUiState` |
| `:core:domain` | Pure Kotlin (JVM) | Session models, the state machine (`FocusRules`), the repository contract, the clock contract |
| `:core:data` | Kotlin JVM | In-memory repository. Room replaces it in the next step |

Dependency rules:

- `:core:domain` depends on no other module and has no Android dependency.
- `:feature:focus` depends on `:core:domain` only. It never sees `:core:data`.
- `:core:data` depends on `:core:domain` only.
- `:app` is the only module that depends on all of them, and it is the only place where contracts are bound to implementations.

The reasoning is in [docs/architecture/001-architecture-decision.md](docs/architecture/001-architecture-decision.md). `.github/scripts/check-architecture.sh` checks these rules.

## Requirements

- JDK 17
- Android SDK 36 (compile and target), minimum SDK 26
- Application ID `org.synchz.focusgarden`

## Build and test

Run from the repository root.

| Task | Command |
|---|---|
| Build the debug APK | `./gradlew :app:assembleDebug` |
| Unit tests | `./gradlew :core:domain:test :core:data:test testDebugUnitTest` |
| Lint | `./gradlew lintDebug` |
| Instrumented tests (needs a running emulator or device) | `./gradlew :app:connectedDebugAndroidTest` |
| Module boundary check | `.github/scripts/check-architecture.sh` |

## Continuous integration

GitHub Actions (`.github/workflows/android-ci.yml`) runs on pull requests and pushes to `beta`, `develop` and `main`, and can be started by hand.

- Job `build`: lists the modules, runs the architecture check, runs the unit tests, runs lint, assembles the debug APK, writes its SHA-256 checksum, and uploads the APK and the reports.
- Job `emulator-launch`: builds the debug and instrumented test APKs, starts an API 34 emulator, runs the launch smoke script (`.github/scripts/launch-smoke.sh`), then runs the instrumented tests `LaunchSmokeTest`, `CancelConfirmationTest` and `RotationTest`.

## How it is built

Focus Garden is the public demonstration app for [android-agent-toolkit](https://github.com/synchz/android-agent-toolkit), a Claude Code plugin with Android skills and agents. The app is developed with that toolkit, and each step leaves an evidence record of what was and was not verified.

- Toolkit revision: commit `527d975bc0565fdd946471d99635b95b1227117a` (develop branch, version 0.1.0-alpha.1).
- Install method: a local plugin, installed at local scope from a clean clone of the toolkit pinned to that commit. The steps are in the toolkit's `docs/installation.md`.
- Used through Claude Code: the `android-agent-toolkit:android-select-architecture` skill chose and recorded the module structure, and the `android-agent-toolkit:android-architect` agent reviewed boundaries. The agent only reports and does not edit.
- The toolkit clone is treated as a versioned dependency. It moves to a new revision only deliberately, and the revision recorded in `CLAUDE.md` is then updated.

## Branch flow

- Feature and fix branches start from `beta` and merge into `beta` by pull request.
- `beta` merges into `develop` by pull request.
- `develop` merges into `main` only after a physical-device test passes and the maintainer approves.
- `main` is the stable default branch.

See [CONTRIBUTING.md](CONTRIBUTING.md) for the details.

## Documentation

- [docs/architecture/](docs/architecture/): architecture decision records.
- [docs/verification/](docs/verification/): one record per step (`FG-00` bootstrap, `FG-01` architecture scaffold, `FG-02` focus timer engine), with the template in its README.

## License

Apache License 2.0. See [LICENSE](LICENSE).
