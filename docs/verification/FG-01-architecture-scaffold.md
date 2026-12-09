# FG-01 Architecture scaffold: verification record

| Field | Value |
|---|---|
| Date | 2026-12-06 |
| App commit | 73ac855 (verified by CI run 47765331115). Earlier: 11e7ae9 was verified by CI run 47672251780, and 58ea28a changed only this record |
| Toolkit commit | 527d975 |
| Claude Code version | 2.1.332 |
| Claude model | claude-sonnet-5-5 |
| Approved by | Pending |

## Capability invoked

- Skill `android-agent-toolkit:android-select-architecture`, invoked with arguments `. focus`.
- Agent `android-agent-toolkit:android-architect`, invoked read-only twice: once for the architecture proposal and once for the post-scaffold check against the decision record.

## Architecture decision

- Selected: four modules, `:app`, `:feature:focus`, `:core:domain` (Kotlin JVM) and `:core:data` (Kotlin JVM). Hilt bindings in `:app`. No use cases yet. In-memory repository first.
- Rejected: single module, three modules, five modules with `:core:designsystem` now, Hilt bindings inside `:core:data`, per-feature domain modules, one use case per repository call.
- The skill and the agent both recommended deferring `:core:designsystem`. This was accepted.
- Full record: `docs/architecture/001-architecture-decision.md`.

## Files changed

Root: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`, `gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`, `gradle/wrapper/gradle-wrapper.properties`.

CI and docs: `.github/workflows/android-ci.yml`, `.github/scripts/check-architecture.sh`, `.github/scripts/launch-smoke.sh`, `docs/architecture/001-architecture-decision.md`, `docs/verification/FG-01-architecture-scaffold.md`.

`:core:domain`: `FocusPreset`, `FocusSession`, `Clock`, `FocusSessionRepository`, tests `FocusPresetTest`, `FocusSessionTest`.

`:core:data`: `InMemoryFocusSessionRepository`, `NanoTimeClock`, test `InMemoryFocusSessionRepositoryTest`.

`:feature:focus`: `FocusUiState`, `FocusViewModel`, `FocusScreen` (route and stateless screen), strings, test `FocusViewModelTest`.

`:app`: instrumented test `LaunchSmokeTest`, `FocusGardenApplication`, `MainActivity`, `di/DataModule`, `ui/theme` (`Theme`, `Color`), manifest, strings, day and night window themes.

## Verification

Local Gradle: not run, reason: builds are run in CI for this PR.

CI results:

- Run 1 (head 005e22d): failed at "Unit tests", 3 of 5 `FocusViewModelTest` tests. See Manual interventions.
- Run 2: https://github.com/synchz/focus-garden-android/actions/runs/47672251780
  - Head commit: 11e7ae91be4485335af1df1fe8950b47e7e66a06
  - Conclusion: success
  - Environment: ubuntu-latest, Temurin JDK 17, Gradle 8.13 via the wrapper
  - Every step passed.
- Run 3: https://github.com/synchz/focus-garden-android/actions/runs/47765331115
  - Workflow: Android CI, event `pull_request`
  - Head commit: 73ac855
  - Conclusion: success
  - Job `build` (id 146449068890): success. Module listing, architecture boundary check (`.github/scripts/check-architecture.sh`), unit tests (16 of 16 passed, 0 failures), `lintDebug` and `assembleDebug` all passed.
  - Job `emulator-launch` (id 146449068529): success. See Launch on emulator.
- Evidence level reached for the architecture capability: 4 (Android build verified in CI). The emulator launch below is an emulator result only, not a physical device result.

| Check | Command | Result |
|---|---|---|
| Modules resolve | `./gradlew projects` | PASS (CI run 2, exit 0) |
| Domain purity | `./gradlew :core:domain:dependencies --configuration compileClasspath` | PASS (CI run 2, exit 0). The classpath contains only kotlinx-coroutines-core 1.10.2, kotlin-stdlib 2.2.21 and org.jetbrains:annotations, no Android or AndroidX artifact |
| Unit tests | `./gradlew :core:domain:test :core:data:test testDebugUnitTest` | CI run 1 (head 005e22d): FAIL at "Unit tests", 3 of 5 `FocusViewModelTest` tests. CI run 2: PASS (exit 0), 16 tests, 0 failures: `FocusPresetTest` 2, `FocusSessionTest` 2, `InMemoryFocusSessionRepositoryTest` 7, `FocusViewModelTest` 5 |
| Lint | `./gradlew lintDebug` | PASS (CI run 2, exit 0) |
| Build | `./gradlew :app:assembleDebug` | PASS (CI run 2, exit 0) |
| APK checksum and artifact | `sha256sum app-debug.apk`, artifact `focus-garden-debug-apk` | PASS (CI run 2). Artifact contains `app-debug.apk` and `app-debug.apk.sha256`, SHA-256 `d8378ff4e15c20c754fc5890508c639f5148618d78a6b43ecc4e077c60f6c8bc`, retention 14 days |
| Static: domain has no Android or AndroidX imports or plugins | `grep` over `core/domain` | Passed locally (no matches) |
| Static: feature has no dependency on data | `grep` for `core:data` in `feature` build and sources | Passed locally (only a comment in the build file mentions it, no `project(":core:data")`) |
| Static: data depends only on domain | read `core/data/build.gradle.kts` | Passed locally (one project dependency, `:core:domain`) |
| Wrapper jar checksum | sha256 of the downloaded jar against the published `.sha256` | Passed locally (matched) |
| Launch on a physical device | `installDebug` and start the app on a phone | NOT RUN, reason: no physical device attached yet. A manual check on a phone is planned before this PR's evidence reaches level 5 |

Checks added after CI run 2, results from CI run 3 (head 73ac855):

| Check | Command | Result |
|---|---|---|
| Architecture boundaries | `.github/scripts/check-architecture.sh` (replaces the print-only domain classpath step in the `build` job) | PASS (CI run 3, job `build`). The static layer was also run locally against a copy with deliberately broken build files, where it reported each violation and exited 1, and it passed on the real files |
| Unit tests, lint, assemble | same commands as above | PASS (CI run 3, job `build`): 16 of 16 unit tests passed with 0 failures, `lintDebug` passed, `assembleDebug` passed |
| Launch on emulator and instrumented test | job `emulator-launch`, see Launch on emulator | PASS (CI run 3, job `emulator-launch`) |

The architecture check fails when `:core:domain` has a project dependency or an Android, AndroidX, Hilt, Dagger or KSP library or plugin, when `:core:data` depends on a project other than `:core:domain`, when `:feature:focus` depends on `:core:data` or `:app`, or when any module depends on `:app`. It also reads the `:core:domain` compile classpath and fails on any `android`, `androidx` or `com.google.dagger` artifact. An unknown module build file also fails the check, so a new module must be added to the script.

Other changes in this round: every action in the workflow is pinned to a full commit SHA with the tag as a comment, checkout uses `persist-credentials: false`, and `FocusViewModelTest` now creates each ViewModel through a `ViewModelStore` that is cleared after every test, so `viewModelScope` is cancelled. These were not run locally.

## Launch on emulator

Run in CI on this PR (run 47765331115, head 73ac855, job id 146449068529). Result: PASS on an emulator.

- Job: `emulator-launch` in `.github/workflows/android-ci.yml`, ubuntu-latest, 45 minute timeout, parallel to `build`.
- Emulator: API 34, x86_64, `google_apis`, `pixel_6` profile, animations disabled, headless with software rendering, started by `reactivecircus/android-emulator-runner` after KVM is enabled.
- Steps: assemble the debug APK and the instrumented test APK, print the APK SHA-256 to the log and the step summary, then run `.github/scripts/launch-smoke.sh` and `./gradlew :app:connectedDebugAndroidTest` on the emulator.
- Smoke script passes only if: the APK installs, `am start -W` reports `Status: ok`, the process id for `org.synchz.focusgarden` exists after a short wait, and logcat has no `FATAL EXCEPTION` for the package. It saves a screenshot and logcat.
- Instrumented test: `LaunchSmokeTest` starts the real application and `MainActivity`, checks the Focus screen is shown, selects the 15 minute preset, starts a session, checks the running state, cancels it and checks the screen is idle again.
- Artifact `focus-garden-emulator-launch` (always uploaded): screenshot, logcat, APK checksum, `app/build/reports/androidTests/` and `app/build/outputs/androidTest-results/`.

Recorded results from CI run 3:

- Environment: API 34 `google_apis` x86_64 emulator, `pixel_6` profile, `reactivecircus/android-emulator-runner` v2.38.0 on ubuntu-latest with KVM.
- Debug APK SHA-256: `61947a9202259327930a14ebe671b65aef312f97be8741fca15ef42678ac7ac9`. This APK was built inside the `emulator-launch` job. The `build` job builds its own APK from the same commit, so it is a separate build and its checksum is not claimed to match.
- `launch-smoke.sh`: PASS. `adb install` succeeded, `am start -W` reported `Status: ok`, the process was still running afterwards (pid 3248), and logcat had no `FATAL EXCEPTION` for `org.synchz.focusgarden`. The screenshot and logcat are saved in the artifact `focus-garden-emulator-launch`.
- `connectedDebugAndroidTest`: PASS. `LaunchSmokeTest.focusScreenStartsAndCancelsASession` passed, 1 of 1, on `emulator-5554` (Android 14), in 6.9 s. The Focus screen was shown, the 15 minute preset was selected, the session started and was shown as running, it was cancelled, and the screen returned to idle.

The real-device check is separate and stays NOT RUN. An emulator result does not replace it.

Wrapper checksums:

- `gradle-wrapper.jar`: `81a82aaea5abcc8ff68b3dfcb58b3c3c429378efd98e7433460610fecd7ae45f`
- `gradle-8.13-bin.zip` (`distributionSha256Sum`): `20f1b1176237254a6fc204d8434196fa11a4cfb387567519c61556e8710aed78`

## Review findings

From the read-only architect check of the generated structure (nothing was compiled):

- Dependency direction, domain purity, ViewModel depending on contracts only and Hilt wiring: no defects found by reading.
- Cleanup applied: unused `ui-tooling-preview`, `ui-tooling` and `core-ktx` declarations removed from `:app`.
- Compile risk: the `hiltViewModel` import from `androidx.hilt.lifecycle.viewmodel.compose`. The published metadata exposes it through `hilt-navigation-compose` 1.3.0, but it compiled in CI run 2.
- Compile risk resolved: Hilt 2.57.2 with KSP 2.2.21-2.0.5 and Kotlin 2.2.21 compiled and generated Hilt components in CI.
- No `.gitignore` in this change, as another PR owns it.
- Suggestion first not acted on: `onStartClicked` read state that may be the initial value when no collector is subscribed. This was later fixed, see the CI run 1 note under Manual interventions.

## Notes for later PRs

- Process note: future PRs keep skill invocation, recommendation, architect review, maintainer decision and code generation as separate commits where practical.
- Retained: the Gradle wrapper comes from the official Gradle distribution with its checksum verified (see Manual interventions and Wrapper checksums).

## Manual interventions

- The wrapper files `gradlew`, `gradlew.bat` and `gradle-wrapper.jar` were downloaded from the official gradle/gradle repository at tag v8.13.0 and checked against the published checksum, instead of being generated by a local Gradle run.
- Edits made after the architect check: the unused-dependency cleanup above, and the matching ADR table row.
- CI run 1 failed in `:feature:focus:testDebugUnitTest`: 3 of 5 `FocusViewModelTest` tests failed. Compilation, Hilt and KSP succeeded. Cause: `uiState` uses `stateIn` with `WhileSubscribed`, and the test collector was launched on the default test dispatcher, so it had not started when the assertions read `uiState.value`. The value stayed at the initial state. This also exposed a real defect: `onStartClicked` checked `uiState.value.canStart`, which is stale without a subscriber, so the one-active-session rule depended on UI state. Fix: `onStartClicked` no longer reads `uiState`; the rule is documented in the `FocusSessionRepository` KDoc and enforced by `InMemoryFocusSessionRepository`, with a new test in `:core:data`. The test fake now follows the contract, and the test collector runs on `UnconfinedTestDispatcher(testScheduler)` with `Dispatchers.setMain` and `resetMain`. These tests were not re-run locally. CI run 2 passed all 16 tests.

## Known limitations

- In-memory repository only. Sessions are lost when the process ends.
- The timer engine is not implemented. The Start button records an active session and the screen says the countdown is not built yet.
- No launch on a physical device yet (not run). The emulator launch passed in CI run 3 and is a separate check.
- No launcher icon.
- Branch protection is unavailable on the private repository.
- CI workflow triggers only on pull requests and pushes to beta, develop and main.

## Verdict per acceptance criterion

| Criterion | Verdict |
|---|---|
| Decision recorded in an ADR | PASS (file exists) |
| Modules match the decision | PASS (CI, `projects`) |
| Domain module is pure Kotlin | PASS statically and in CI (classpath listing) |
| Feature does not depend on data | PASS statically |
| Data depends only on domain | PASS statically |
| Wrapper pinned and verified | PASS for jar checksum, and CI ran Gradle 8.13 via the wrapper |
| Unit tests pass | PASS (CI run 2 and CI run 3, 16 tests, 0 failures) |
| Lint has no errors | PASS (CI run 2 and CI run 3) |
| Debug build assembles | PASS (CI run 2 and CI run 3) |
| App launches to the Focus screen | PASS on an emulator (CI run 3: API 34 emulator, smoke script and `LaunchSmokeTest` both passed). Physical device: NOT RUN |
| Module boundaries checked by a script that fails CI | PASS (CI run 3, `check-architecture.sh` passed in job `build`) |

Overall: every criterion passes in CI at head 73ac855 (run 47765331115, conclusion success). The one open item is the launch check on a physical device, which was not run. Evidence level stays at 4 until that check is done.
