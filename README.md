# Focus Garden

An offline-first Android app that turns completed focus sessions into a growing virtual garden. Kotlin, Jetpack Compose and Material 3, six Gradle modules, a Room database, and no network, backend or account.

Focus Garden is the flagship sample app for [agent-toolkit-for-android](https://github.com/synchz/agent-toolkit-for-android). It is built with Claude Code and that toolkit, and every step leaves a verification record of what was checked and what was not (see [How this app is built](#how-this-app-is-built)).

This README describes the `beta` branch. Work in open pull requests is not described here until it merges.

## Screenshots

| | Focus (idle) | Focus (running) | Garden | History |
|---|---|---|---|---|
| Light | <img src="docs/screenshots/focus-idle-light.png" width="180" alt="Focus screen, light theme, idle with the 25 minute preset and the General tag selected, the other tags Deep work, Study, Reading and Creative, and 25:00 in the ring"> | <img src="docs/screenshots/focus-running-light.png" width="180" alt="Focus screen, light theme, a 25 minute session tagged General running at 17:42, length and tag chips dimmed, with Pause and Cancel session"> | <img src="docs/screenshots/garden-light.png" width="180" alt="Garden screen, light theme, 15 plants grown, milestone card with Thriving Grove reached, the summary In view: 3 sprouts, 7 saplings, 5 mature trees, and a grid of plants"> | <img src="docs/screenshots/history-light.png" width="180" alt="History screen, light theme, 15 sessions and 7 h 50 min of focus, a daily streak card with a current and best streak of 7 days, the seven day bar chart and the Share summary button"> |
| Dark | <img src="docs/screenshots/focus-idle-dark.png" width="180" alt="Focus screen, dark theme, idle with the 25 minute preset and the General tag selected"> | <img src="docs/screenshots/focus-running-dark.png" width="180" alt="Focus screen, dark theme, session running at 17:42"> | <img src="docs/screenshots/garden-dark.png" width="180" alt="Garden screen, dark theme, 15 plants grown, milestone card and plant grid"> | <img src="docs/screenshots/history-dark.png" width="180" alt="History screen, dark theme, totals, daily streak card and seven day chart"> |

Source: the `focus-garden-screenshots` artifact of [Android CI run 51576487756](https://github.com/synchz/focus-garden-android/actions/runs/51576487756), the push to `beta` at `a47447f`, after FG-09 ([PR #18](https://github.com/synchz/focus-garden-android/pull/18)) merged. So the screens show the app after FG-09 to FG-14: the tag chips on Focus, the daily streak card and Share summary on History, and the Garden summary with its corrected ", " spacing. They replace the first set, from [run 51458107707](https://github.com/synchz/focus-garden-android/actions/runs/51458107707) (PR #21, before FG-10, FG-11 and FG-12 merged). Details:

- The manifest records revision `a47447f` (`a47447ff47c22b1d191fec69345d33b18a4a050f`) and `RESULT: OK`.
- Device: API 34 Google APIs emulator (`sdk_gphone64_x86_64`) in CI. Not a physical device.
- `DemoScreenshotTest` draws the real navigation host and ViewModels in a 400 x 800 dp frame at font scale 1, with animations off and locale en-US. The data is 15 completed sessions over 10 days, seeded into an in-memory Room repository with fake clocks. "Today" is 2026-12-21 (UTC).
- The capture ran twice and produced byte-identical files. [docs/screenshots/manifest.txt](docs/screenshots/manifest.txt) holds the SHA-256 of each file. The copies here are unchanged and match it.
- These are demo images, not reference images. No test compares the app against them.

## What the app does

### Focus

- Choose a session length: 1, 15, 25 or 50 minutes.
- Optionally tag the session: General (the default), Deep work, Study, Reading or Creative. A tag is only a label for History; it never changes timing or credit.
- Start, pause and resume. Cancel asks first ("Keep going" or "Discard session"). Only one session can be active.
- A countdown ring and the remaining time. Time is measured with a monotonic clock (`SystemClock.elapsedRealtime()`), never with wall-clock time.
- A session that runs to its full length is recorded exactly once. If it runs out while the app is in the background, it is reconciled when the app returns to the foreground: the Focus screen asks the repository to record the expired session, and nothing is recorded twice if it was already recorded. A short sprout animation plays once per completion.
- Sessions survive rotation, activity recreation and process death within the same boot. After a reboot, or when the boot cannot be confirmed, an active session is interrupted with no credit, and a one time notice says so.
- Loading until the stored state is known, and an Error state with Retry when storage fails.
- Completion feedback preferences, opened from the button in the Focus top bar: a short vibration when a session you are watching completes (on by default), and an opt-in local notification when a session completes while the app is in the background (off by default). The choices are stored on the device. With the notification on, a running session also has an inexact alarm (`setAndAllowWhileIdle`, no exact alarm permission) on the same monotonic clock, set for its end. When it fires, the app records the completion if it is not recorded yet and posts at most one notification per completion, only if the app is not visible and notifications are allowed. In Doze the alarm can arrive some minutes late; the session's credit never depends on it. The notification is removed when the app becomes visible.

### Garden

- One plant per completed session. The stage follows the focused time: seed under 15 minutes, sprout under 25, sapling under 50, mature tree at 50 or more. Appearance comes from the session id alone, through a fixed mixer pinned by a unit test, so the garden looks the same after a restart.
- Up to 28 plants are shown, newest first, with the lifetime count.
- Tap a plant for its detail: species, stage, focus time, completion date and "plant N of M". It opens as a bottom sheet, or as a dialog when animations are off.
- Milestones: First Sprout (1 plant), Budding Patch (5), Thriving Grove (10) and Full Bed (28), with progress to the next one.
- Plants are derived from the session records. There is no plants table.

### History

- Lifetime totals: sessions completed and total focus time.
- Daily streaks: the current streak and the best streak, in days with at least one completed session.
- A seven-day bar chart that ends today. It follows local midnight and changes of date, time and time zone.
- A read-only list of completed sessions, each with the date and time it was recorded, in the time zone it was recorded in. A legacy row without a stored date shows "Unknown date".
- Filters for the list by date window (7D, 30D, All) and by tag. They limit the list and the summary only, never the totals, streaks or chart.
- Share summary: a plain text summary handed to the system share sheet (no permission, no network).

### Across the app

- Adaptive navigation between Focus, Garden and History: a Material 3 bottom navigation bar below 600 dp of window width, and a navigation rail at the start edge from 600 dp (tablets, unfolded foldables, phones in landscape). Switching tabs never touches a running session. Back on Garden or History returns to Focus.
- Fixed light and dark color schemes (no dynamic color), with contrast checked by a unit test.
- When animations are switched off in the system settings, nothing animates.
- Screen reader labels, headings and one announced status line. Touch targets are at least 48 dp. The layouts are built for 200% font scale (checked by Compose tests in CI, not by a person on a device).
- An adaptive launcher icon with a monochrome layer for themed icons.

## Offline and private by design

- No network permission. The packaged APK requests two permissions, both in the allowlist of the release APK check (`check-release-apk.sh`):
  - `android.permission.POST_NOTIFICATIONS`, declared by the app's own manifest ([AndroidManifest.xml](app/src/main/AndroidManifest.xml)) for the optional completion notification. On Android 13 and later it is a runtime permission, and the app asks for it only when the user turns the completion notification on. If it is not granted, the completion is shown in the app only.
  - `org.synchz.focusgarden.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, which androidx.core adds: an app-private signature permission that androidx.core declares and requests for its own `ContextCompat.registerReceiver` support below API 33. It grants no network or user data access.

  The release APK check fails on any other permission, also one a library merges in.
- No backend, accounts, analytics or crash reporting library. No data leaves the device.
- No cloud backup and no device-to-device transfer of app data: `android:allowBackup="false"` together with `data_extraction_rules.xml` (API 31 and later) and `backup_rules.xml` (API 26 to 30), which exclude the `root`, `file`, `database`, `sharedpref` and `external` domains for cloud backup and device transfer. `OfflinePolicyTest` checks this.
- Exported components: the launcher activity, and androidx.profileinstaller's `ProfileInstallReceiver`, which only holders of `android.permission.DUMP` (adb, the system) can call. The release APK check fails on any other. The History screen's date and time receiver is registered at runtime, only while the screen is shown. On API 33 and later it is registered with `RECEIVER_NOT_EXPORTED`. On API 26 to 32 it is registered without a flag and listens only for the protected date, time and time zone broadcasts, which only the system can send.

## Architecture

Six Gradle modules with enforced boundaries. The decision and its reasons are in [docs/architecture/001-architecture-decision.md](docs/architecture/001-architecture-decision.md).

```mermaid
graph TD
    app[":app<br/>Android application, Hilt"]
    focus[":feature:focus<br/>Compose, Hilt"]
    garden[":feature:garden<br/>Compose, Hilt"]
    history[":feature:history<br/>Compose, Hilt"]
    domain[":core:domain<br/>pure Kotlin JVM"]
    data[":core:data<br/>Room, no Hilt"]
    app --> focus
    app --> garden
    app --> history
    app --> data
    app --> domain
    focus --> domain
    garden --> domain
    history --> domain
    data --> domain
```

| Module | Kind | Responsibility | May depend on |
|---|---|---|---|
| `:app` | Android application (Hilt, KSP) | Application class, single activity, adaptive navigation (bar or rail), theme, Hilt bindings (`di/DataModule.kt`), Android clock, boot identity and zone providers, backup and offline policy | all five modules below |
| `:feature:focus` | Android library (Compose, Hilt, KSP) | Focus screen, `FocusViewModel`, `FocusUiState` | `:core:domain` |
| `:feature:garden` | Android library (Compose, Hilt, KSP) | Garden screen, plant art, plant detail, milestones, `GardenViewModel` | `:core:domain` |
| `:feature:history` | Android library (Compose, Hilt, KSP) | History screen, chart, totals, session list, `HistoryViewModel` | `:core:domain` |
| `:core:domain` | Pure Kotlin JVM | Models, the session state machine (`FocusRules`), restore timing, Garden and History rules, repository and clock contracts | no project module |
| `:core:data` | Android library (Room, KSP, no Hilt) | Room database (schema version 3, migrations 1 to 2 and 2 to 3), internal `RoomFocusRepository`, public `FocusRepositoryFactory` | `:core:domain` |

Boundary rules:

- `:core:domain` has no project dependency and no Android, AndroidX (including Compose and Room), Hilt or Dagger dependency.
- A feature module depends on `:core:domain` only: never on `:core:data`, `:app` or another feature. Cross-feature navigation is an event that `:app` wires.
- `:core:data` depends on `:core:domain` only.
- Room stays inside `:core:data`: no other module declares, imports or compiles against it, and Room is not exposed with `api(...)`. The Room classes, interfaces and objects are `internal`.
- Nothing depends on `:app`.
- Only `:app` binds contracts to implementations (`di/DataModule.kt`). Other modules get a `FocusSessionRepository` from `FocusRepositoryFactory`.

[`.github/scripts/check-architecture.sh`](.github/scripts/check-architecture.sh) enforces the first five rules. It reads every module build file and the sources it needs for the Room rules, and it resolves the compile classpaths of `:core:domain`, the three features and `:app`. It fails closed: a new module fails the check until the script knows it. [`test-check-architecture.sh`](.github/scripts/test-check-architecture.sh) tests the check with planted violations. The last rule is a convention, as are injected clocks, stateless composables and one immutable UI state per feature. Code review and tests keep them, not the script.

In test scopes only, `:app` (`androidTest`) and `:core:data` (`test`, `androidTest`) also use the `:core:domain` test fixtures: shared repository contract tests and fake clocks. These edges point at `:core:domain` like the main ones, so the graph leaves them out.

There is no `:core:designsystem` module yet. Garden and History repeat two small helpers from Focus. The decision record names the next change that creates the module.

## Requirements

- JDK 17
- Android SDK 36 (compile and target). Minimum SDK 26.
- Gradle 8.13 through the wrapper ([gradle-wrapper.properties](gradle/wrapper/gradle-wrapper.properties)), Android Gradle plugin 8.11.1 and Kotlin 2.2.21. The library and plugin versions are in [gradle/libs.versions.toml](gradle/libs.versions.toml).
- Application ID `org.synchz.focusgarden`

## Build, test and run locally

Run from the repository root.

| Task | Command |
|---|---|
| Debug APK | `./gradlew :app:assembleDebug` |
| Install and run on a device or emulator | `./gradlew :app:installDebug`, then open Focus Garden |
| Unit tests (all modules; `:core:data` is an Android library, so it has no `test` task) | `./gradlew :core:domain:test testDebugUnitTest` |
| Lint | `./gradlew lintDebug lintRelease` |
| Instrumented tests in `:app` and `:core:data` (needs a running emulator or device) | `./gradlew connectedDebugAndroidTest` |
| Module boundary check, and its self test | `.github/scripts/check-architecture.sh`, `.github/scripts/test-check-architecture.sh` |
| Release APK (unsigned, R8 and resource shrinking) | `./gradlew :app:assembleRelease` |
| Release APK check (permissions, exported components, debuggable, backup, cleartext, obfuscation); needs `ANDROID_HOME` or `AAPT2` | `.github/scripts/check-release-apk.sh app` |

There is no signing key in the repository. The release build is unsigned. CI signs a copy with a throwaway key only to launch it on the emulator.

## Continuous integration

[`android-ci.yml`](.github/workflows/android-ci.yml) runs on pull requests and pushes to `beta`, `develop` and `main`:

- `build`: the architecture check and its self test, the release APK check self test, unit tests, a strict check that the exported Room schema is committed, lint (debug and release), the debug APK with a checksum, and the unsigned R8 release APK with its check, a checksum and the R8 mapping files as an artifact.
- `emulator-launch` (API 34 emulator): the launch smoke, a process death smoke in a background-kill scenario and a force-stop scenario, the instrumented tests in `:app` and `:core:data`, and the release launch smoke, which installs the minified APK and opens every tab.
- `visual-evidence` (pull requests only): before and after screenshots of the base and head builds on an API 34 emulator, for the PR description. Cosmetic differences never fail it.

[`emulator-gate.yml`](.github/workflows/emulator-gate.yml) runs [`emulator-gate.sh`](.github/scripts/emulator-gate.sh) on **API 26, 34 and 36** (Google APIs x86_64 emulators, cold boot): the launch smoke, the instrumented tests and a scripted user flow. The flow starts, pauses, resumes and completes a session, kills and restores the process, then runs `adb reboot` on the emulator and checks the interruption notice and the bottom navigation. It runs on every pull request into `develop` and `main`, and on pull requests into `beta` only when the gate files change.

## Verification status

Each step has a record in [docs/verification/](docs/verification/) that lists the commands, their results and what was not run. Summary for the last verified `beta` revision (`a47447f`, after FG-09 merged):

| Check | Where | Result |
|---|---|---|
| Architecture check, unit tests, schema check, lint, debug and R8 release APKs, release APK check | CI `build`, [run 51576487756](https://github.com/synchz/focus-garden-android/actions/runs/51576487756) (push to `beta`, `a47447f`) | passed |
| Instrumented tests on the API 34 emulator: 146 in `:app` (2 skipped: `DemoScreenshotTest`, which runs only with `fgScreenshots=true`), 96 in `:core:data` | CI `emulator-launch`, same run | passed, 0 failed |
| Launch smoke, process death smokes and release launch smoke on the API 34 emulator | CI `emulator-launch`, same run | passed |
| Emulator gate on API 26, 34 and 36 | [run 50745932073](https://github.com/synchz/focus-garden-android/actions/runs/50745932073), on the FG-06 head `6f0455d` ([PR #12](https://github.com/synchz/focus-garden-android/pull/12)) | passed on FG-06 (see the [FG-14 record](docs/verification/FG-14-readme-docs-showcase.md)). Not run since: the later merges into `beta` (FG-07, FG-08, FG-13, FG-10, FG-11, FG-12, FG-14, FG-09 and docs and config PRs) did not change the gate files, so the gate did not run on them. It runs again on the next pull request into `develop` |
| Light and dark screenshots on the API 34 emulator | [run 51576487756](https://github.com/synchz/focus-garden-android/actions/runs/51576487756) (push to `beta`, `a47447f`) | captured and checked (see [Screenshots](#screenshots)) |
| Physical device | Maintainer report of 2026-12-07 ([record](docs/verification/physical-device-check-2026-12-07.md)) | reported working. That build came before the Garden and History screens, and the phone model and per-check results were not recorded |

Not done yet:

- No physical device run of the Garden, History, navigation, plant detail or release build.
- No TalkBack run. No person has checked 200% font scale or the animations on a device. Compose tests and a CI recording cover them.
- No reboot test on a physical device. The emulator gate reboots an emulator.
- No signed release, App Bundle, Baseline Profile or Play upload.

## How this app is built

Focus Garden is the flagship sample app for [agent-toolkit-for-android](https://github.com/synchz/agent-toolkit-for-android) (`synchz/agent-toolkit-for-android`), a Claude Code plugin with Android skills, specialist agents and the `aat` command line. The app is developed with Claude Code and that toolkit, one story at a time (FG-00, FG-01 and so on):

- Skills guide the work. For example, `android-select-architecture` chose and recorded the module structure, and `android-ui-engineering`, `jetpack-compose` and `android-accessibility` shaped the Garden detail sheet.
- Read-only specialist agents review it. For example, `android-architect` reviews boundaries and `android-reviewer` reviews diffs. The agents report only and do not edit.
- The `aat` command line supplies tool checks. For FG-08, aat ui-test was exercised and exposed verification gaps, including a toolkit defect. Garden interactions were subsequently verified through API 34 instrumented tests. In FG-14, aat inspect supplied static project facts and aat refine checked the story plan. See the [FG-08 verification record](docs/verification/FG-08-garden-polish-a11y.md).
- A person decides what merges. Every PR that changes code, build files, CI or schemas carries a verification record. Nothing is reported as passed without its command and result.

Toolkit revisions: the install recorded in [CLAUDE.md](CLAUDE.md) is revision `527d975` (version 0.1.0-alpha.1, plugin name `android-agent-toolkit`). FG-07 to FG-14 were worked with a clone at `6126e97` (version 0.2.0-rc.1, plugin name `agent-toolkit-for-android`); the install pin was not moved. The records of those steps name the revision they used. The toolkit is treated as a versioned dependency and is never edited from this repository. Toolkit defects found while building the app are written down for the toolkit maintainers, outside this repository.

## Branch flow

- Feature and fix branches start from `beta` and merge into `beta` by pull request.
- `beta` merges into `develop` by pull request.
- `develop` merges into `main` only after a physical-device test passes and the maintainer approves.

See [CONTRIBUTING.md](CONTRIBUTING.md).

## Documentation

- [docs/architecture/](docs/architecture/): the architecture decision record.
- [docs/verification/](docs/verification/): one record per step, the evidence levels and the template.
- [docs/screenshots/](docs/screenshots/): the CI screenshots shown above and their manifest.
- [CLAUDE.md](CLAUDE.md): project instructions for Claude Code, with the current state and where things live.

## License

Apache License 2.0. See [LICENSE](LICENSE).
