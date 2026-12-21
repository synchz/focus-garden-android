# FG-06: History screen, three tab navigation and API 34 emulator gate (Epics 3, 4 and 5)

Date: 2026-12-21
App commit: branch `feat/garden-and-history-vibe` at 108a434 (FG-05). Not committed yet: the results below are for the uncommitted working tree on top of 108a434.
Toolkit commit: 527d975bc0565fdd946471d99635b95b1227117a
Claude Code version: 2.1.332
Claude model: claude-opus-5-5

## Capability invoked

- Skill: none.
- Agent: none. `:feature:history` follows decision record rule 5, written for it in FG-05; the architecture check enforces it.

Highest evidence level reached: 4 (Android build verified). Gradle builds, JVM unit tests and lint ran on the workstation (JDK 17.0.21, Android SDK 36). The instrumented tests were compiled but not run: there is no emulator on the workstation. No physical device, no TalkBack run.

## Design summary

- `:feature:history` (new, same plugins and dependencies as `:feature:garden`, depends on `:core:domain` only): `HistoryUiState` (Loading, Failed, Ready.Empty, Ready.Populated; rows as `HistorySessionRow`), `HistoryViewModel` (repository state combined with today's local date and zone from the injected `WallClock` and `ZoneProvider`; re-read just after local midnight, at most every 60 s, and at once on resume and on the date, time and zone change broadcasts), `HistoryRoute` and stateless, read-only `HistoryScreen` (lifetime totals, seven day bar chart with one spoken description per bar, completed sessions newest first), `CalendarChangeEffect`, `HistoryDurations`, `HistorySpacing`, `HistoryTestTags`, `HistorySemanticsKeys`, and the reduced motion reader repeated in the Garden pattern.
- `:core:domain`: `HistoryEntry` gains `recordedZoneId` (default null), so a row's time is shown in the zone of its stored date. No other change; no schema change (Room stays at version 2, `core/data/schemas` unchanged).
- `:core:data`: `FocusRepositoryFactory.createInMemory(...)`, a Room repository on an in-memory database for instrumented tests in other modules. The app still uses `create(...)`.
- `:feature:focus`: `FocusSessionTicker`, which keeps the Focus ViewModel state collected on every tab, so a session that runs out while Garden or History is shown is completed at once (found while building the tabs: without it the session stayed uncompleted until Focus was shown again).
- `:app`: `ui/navigation/FocusGardenNavHost` (Material 3 `NavigationBar`, saved enum plus `rememberSaveableStateHolder`, back returns to Focus, activity scoped ViewModels), `TopLevelDestination`, `AppTestTags`, three vector icons, three labels. No navigation-compose (see the decision record). No permission added.
- CI: `emulator-gate.yml` matrix `[26, 34, 36]`; `emulator-gate-flow.sh` stage g checks the tabs and a lifetime count of exactly one in History and Garden after the reboot stage. The `scope` job is unchanged.

## Files changed

- Settings and build: `settings.gradle.kts`, `app/build.gradle.kts`, `feature/history/build.gradle.kts` (new).
- `:feature:history` main (new): `HistoryUiState.kt`, `HistoryViewModel.kt`, `HistoryScreen.kt`, `CalendarChangeEffect.kt`, `HistoryDurations.kt`, `HistorySpacing.kt`, `HistoryTestTags.kt`, `HistorySemantics.kt`, `ReducedMotion.kt`, `AndroidManifest.xml`, `res/values/strings.xml`. Tests (new): `HistoryViewModelTest.kt`.
- `:feature:focus`: `FocusSessionTicker.kt` (new).
- `:core:domain`: `History.kt`, `HistoryRulesTest.kt`.
- `:core:data`: `FocusRepositoryFactory.kt`.
- `:app` main: `MainActivity.kt`, `ui/navigation/FocusGardenNavHost.kt` and `TopLevelDestination.kt` (new), `res/drawable/ic_nav_focus.xml`, `ic_nav_garden.xml`, `ic_nav_history.xml` (new), `res/values/strings.xml`. Tests: `OfflinePolicyTest.kt`; instrumented (new) `BottomNavigationTest.kt`, `SeededNavigationTest.kt`, `HistoryScreenTest.kt`.
- Scripts and CI: `.github/scripts/check-architecture.sh`, `.github/scripts/test-check-architecture.sh`, `.github/scripts/emulator-gate-flow.sh`, `.github/workflows/emulator-gate.yml`.
- Docs: `CLAUDE.md`, `docs/architecture/001-architecture-decision.md`, `docs/verification/README.md`, this record.

## Verification

Run on the workstation with `JAVA_HOME` set to JDK 17.0.21 and `sdk.dir` (in the git-ignored `local.properties`) set to an Android SDK with platform 36.

| Check | Command | Exit code | Result |
|---|---|---|---|
| Architecture check (static and resolved classpaths) | `bash .github/scripts/check-architecture.sh` | 0 | `Architecture check passed.` |
| Architecture check self test | `bash .github/scripts/test-check-architecture.sh` | 0 | `PASS: all 37 cases met their expectation.` (10 new `:feature:history` cases; the unknown-module cases now plant `:feature:settings`) |
| Unit tests, lint, APKs | `./gradlew :core:domain:test testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest` | 0 | `BUILD SUCCESSFUL` |
| Lint | part of the command above | 0 | 17 warnings in `:app`, all already there before (`AndroidGradlePluginVersion`, `GradleDependency`, `NewerVersionAvailable`, `ObsoleteSdkInt`). None from the new code |
| Merged manifest | `grep -c android.permission.INTERNET` on `app/build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml` and `merged_manifests/debug/processDebugManifest/AndroidManifest.xml` | n/a | 0 in both. The only `uses-permission` is the AndroidX `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` (signature level), as before |

Unit tests from the JUnit XML reports: 272 tests, 0 failures, 0 errors. New or changed: `HistoryViewModelTest` 31 (new), `HistoryRulesTest` 19 (5 new), `OfflinePolicyTest` 5 (asserts the history manifest is read). Unchanged and passing: `GardenViewModelTest` 17, `FocusViewModelTest` 46 and the other suites.

Not run:

- `./gradlew connectedDebugAndroidTest`, including the new `BottomNavigationTest`, `SeededNavigationTest` and `HistoryScreenTest` and the existing `LaunchSmokeTest`, `CancelConfirmationTest`, `RotationTest`: the workstation has no `/dev/kvm`, so no emulator can run. They compile (`assembleDebugAndroidTest`). CI runs them.
- The emulator gate (API 26, 34, 36) and its new stage g: needs CI.
- Visual review of the History screen and the navigation bar: no screenshot.
- TalkBack run and physical device run: not done.

## Review findings

None from an agent. Self review: the stat value would have lost its test tag (and uiautomator resource id) inside a `mergeDescendants` column, so the merge was removed; a session expiring while Garden or History was shown was not completed until Focus was shown again, so `FocusSessionTicker` was added, with `SeededNavigationTest.aSessionThatRunsOutOnAnotherTabAppearsThereWithoutSwitching` covering it. One `HistoryViewModelTest` expectation was wrong (2 ms, not 1, from 1 ms before midnight) and was corrected.

## Manual interventions

None.

## Known limitations

- `HistorySpacing` and the reduced motion reader are the third copy of those helpers; the decision record now makes the next change to them create `:core:designsystem`.
- Day names under the bars switch to one letter from 150% font scale so seven still fit; the full date is in each bar's spoken description.
- Ordering by record time follows the wall clock (unchanged from FG-05).

## Verdict

PASS for the architecture checks, build, unit tests and lint on the workstation. NOT RUN for instrumented tests, the emulator gate and device checks.

Approved by:

## Follow-up: CI and emulator gate fixes

CI runs 50742727996 (Android CI) and 50742727939 (Emulator gate) failed on this branch.

Root causes:

- `GardenScreenTest.unreadableRecordsShowANoticeWhenPopulated` and `...WhenEmpty` (API 26, 34, 36): the test tag `garden_unreadable_notice` was on a `Card` that does not merge its descendants, so the tagged node had no text and `assertTextContains` failed. Fixed in `GardenScreen.kt` (`UnreadableNotice`) with `semantics(mergeDescendants = true)` on the card, which also makes TalkBack read the notice as one item. The History `Notice` card had the same shape and got the same change; `HistoryScreenTest.noticesAndUnknownDatesAreShown` now asserts both notice texts.
- Emulator gate stage f on API 36: after the reboot `emulator-gate-flow.sh` sent `KEYCODE_MENU` (82) to a Pixel Launcher that was still starting. It hit an input dispatch ANR (logcat: `ANR in Window{... NexusLauncherActivity}. Reason:Input dispatching timed out ... keyCode=MENU(82)`), and the "Pixel Launcher isn't responding" dialog covered the app, so the uiautomator dump held only the dialog. The failure screenshot shows the app behind it in the expected state (idle, 25:00, Dismiss and Start shown). Fixed in the script: `wm dismiss-keyguard` replaces key 82, and `dump_ui` closes an ANR or crash dialog of another package (logged and saved as `system-dialog-*.xml`), then dumps again; a dialog of this app still fails the stage. No assertion was removed or relaxed.

| Check | Command | Exit code | Result |
|---|---|---|---|
| Architecture self test | `.github/scripts/test-check-architecture.sh` | 0 | all 37 cases met their expectation |
| Architecture check | `.github/scripts/check-architecture.sh` | 0 | Architecture check passed |
| Build, unit tests, lint, test APK | `./gradlew :core:domain:test testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest` (JDK 17) | 0 | BUILD SUCCESSFUL; 278 unit tests, 0 failures, 0 errors |
| Flow script syntax | `bash -n .github/scripts/emulator-gate-flow.sh` | 0 | ok |

Not run: the instrumented tests and the emulator gate (no `/dev/kvm` on the workstation; CI runs them), and `shellcheck` (not installed).
