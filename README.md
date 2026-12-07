# Focus Garden

An offline-first Android app that turns completed focus sessions into a growing virtual garden.

## Status

Early development. The project builds as four Gradle modules and the Focus screen works on a Room database, with light and dark themes, motion and accessibility handling and a launcher icon. Garden and History do not exist yet.

Each step is recorded in [docs/verification/](docs/verification/), which says what was checked, how, and what was not run. No check has been run on a physical device, no TalkBack run has been done and no real reboot test has been run. The FG-04 screen checks run on an emulator in CI only.

## What works today

The Focus screen:

- Choose a session length from the presets (1, 15, 25 and 50 minutes).
- Start, pause and resume a session.
- Cancel a session. A confirmation dialog asks first, with "Keep going" and "Discard session".
- A session that runs to its full length is completed exactly once. If a session expires while the app is in the background, its completion is reconciled when the app returns to the foreground, if it has not already been recorded.
- Sessions are stored in a Room database and survive process death within the same boot. After a reboot, or when the boot cannot be confirmed, an active session is interrupted with no credit, and a one time notice says so.
- A completed session stores its start time, its record time and the local date at record time.
- The screen shows Loading until the stored state is known, and an Error state with Retry when storage fails.
- Only one session can be active at a time.
- The screen survives rotation and activity recreation, and has a landscape layout.
- Time is measured with a monotonic clock (`SystemClock.elapsedRealtime()`), not wall-clock time.
- Light and dark themes with fixed colors (no dynamic color), a defined type scale, and a launcher icon that adapts to the launcher shape and to themed icons.
- The countdown ring moves linearly between ticks while counting down (asserted by unit and Compose tests, not visually reviewed). Pausing can step the ring back by less than one tick.
- When animations are switched off in the system settings, the ring updates in steps and nothing animates.
- A short sprout animation plays once when a session completes. Rotation, recreation and a restart do not replay it. The sprout animation is covered by tests and a CI recording, but not visually reviewed.
- Screen reader support: the ring reads the remaining time in words (updated once a minute while counting down), headings, selected state on the length choices, and one announced status line.
- The layout is built to keep every control usable at 200% font scale in portrait and landscape: controls wrap, the screen scrolls, and touch targets are at least 48dp. This is covered by Compose tests that run in CI, not yet by a device or TalkBack run.

## Planned, not built yet

- Garden screen: one plant for each completed session.
- History screen: the list of sessions, totals, and a seven-day chart.
- Release build and a physical-device test.

The app is fully offline. It has no network access, no backend and no accounts.

## Modules

| Module | Kind | Responsibility |
|---|---|---|
| `:app` | Android application | Application class, single activity, theme, Hilt bindings (`di/DataModule.kt`), the Android clock, boot identity and zone providers |
| `:feature:focus` | Android library | Focus screen, `FocusViewModel`, `FocusUiState` |
| `:core:domain` | Pure Kotlin (JVM) | Session models, the state machine (`FocusRules`), restore timing, the repository contract, the clock contracts |
| `:core:data` | Android library | Room database (schema version 2, with a migration from 1), the internal `RoomFocusRepository`, the public `FocusRepositoryFactory`, and an in-memory reference repository |

Dependency rules:

- `:core:domain` depends on no other module and has no Android dependency.
- `:feature:focus` depends on `:core:domain` only. It never sees `:core:data`.
- `:core:data` depends on `:core:domain` only. `RoomFocusRepository` is `internal`; other modules get a `FocusSessionRepository` from `FocusRepositoryFactory`. There is no Hilt in `:core:data`. Room schema files are committed under `core/data/schemas` and checked in CI.
- `:app` is the only module that depends on all of them, and it is the only place where contracts are bound to implementations. It binds the repository as a singleton.

The reasoning is in [docs/architecture/001-architecture-decision.md](docs/architecture/001-architecture-decision.md).

`.github/scripts/check-architecture.sh` enforces these automatically (it fails closed, and `.github/scripts/test-check-architecture.sh` tests it with planted violations):

- `:core:domain` has no project dependency and no Android, AndroidX, Hilt, Dagger or KSP plugin or library in its build file, and its compile classpath holds none of them.
- `:core:data` depends on no project other than `:core:domain`.
- `:feature:focus` depends on neither `:core:data` nor `:app`, and nothing depends on `:app`.
- Room stays in `:core:data`: `:feature:focus` and `:core:domain` do not mention `androidx.room`, `:app` declares and imports no Room, the `:feature:focus` and `:app` compile classpaths hold no `androidx.room`, `:core:data` does not expose Room with `api(...)`, and every declaration in its `room` package is `internal`.
- Every module build file is covered by a rule, so a new module fails the check until the script knows it.

Everything else described here (injected clocks, no wall clock timing, stateless composables, bindings only in `:app`) is a convention kept by code and tests, not by that script.

## Requirements

- JDK 17
- Android SDK 36 (compile and target), minimum SDK 26
- Application ID `org.synchz.focusgarden`

## Build and test

Run from the repository root.

| Task | Command |
|---|---|
| Build the debug APK | `./gradlew :app:assembleDebug` |
| Unit tests (`:core:data` is an Android library, so it has no `test` task) | `./gradlew :core:domain:test testDebugUnitTest` |
| Lint | `./gradlew lintDebug` |
| Instrumented tests in `:app` and `:core:data` (needs a running emulator or device) | `./gradlew connectedDebugAndroidTest` |
| Module boundary check | `.github/scripts/check-architecture.sh` |
| Test of the boundary check | `.github/scripts/test-check-architecture.sh` |

## Continuous integration

GitHub Actions (`.github/workflows/android-ci.yml`) runs on pull requests and pushes to `beta`, `develop` and `main`, and can be started by hand.

- Job `build`: lists the modules, runs the architecture check self test, runs the architecture check, runs the unit tests, runs the strict Room schema check (it fails when the exported schema is missing, changed or not committed), runs lint, assembles the debug APK, writes its SHA-256 checksum, and uploads the APK and the reports.
- Job `emulator-launch`: builds the debug and instrumented test APKs, starts an API 34 emulator, and runs the launch smoke script (`.github/scripts/launch-smoke.sh`), the process death smoke in a strict background kill scenario, and a separate force-stop scenario. It then runs the instrumented tests in `:app` and `:core:data`.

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
- [docs/verification/](docs/verification/): one record per step (`FG-00` bootstrap, `FG-01` architecture scaffold, `FG-02` focus timer engine, `FG-03` Room persistence), with the template in its README.

## License

Apache License 2.0. See [LICENSE](LICENSE).
