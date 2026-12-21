# FG-05: Garden screen and Garden and History rules (Stage P1.3-A, Epics 1 and 2)

Date: 2026-12-21
App commit: branch `feat/garden-and-history-vibe`, cut from `beta` at 85d27bc. Not committed yet: the results below are for the uncommitted working tree on top of 85d27bc.
Toolkit commit: 527d975bc0565fdd946471d99635b95b1227117a
Claude Code version: 2.1.332
Claude model: claude-opus-5-5

## Capability invoked

- Skill: none.
- Agent: none. The `android-agent-toolkit:android-architect` agent was not invoked for this step. The new module follows decision record rule 5, which was already written for it, and the architecture check now enforces it.

Highest evidence level reached: 4 (Android build verified). Gradle builds, JVM unit tests and lint ran on the workstation (JDK 17.0.21, Android SDK 36). No emulator, no Compose UI test, no physical device, no TalkBack run.

## Scope

Epic 1 (data, storage and sync rules) and Epic 2 (Garden screen). Not in scope: navigation (Epic 4), the History screen (Epic 3). The Garden screen is not reachable in the app yet.

## Design summary

- No plants table, no schema change: Room stays at version 2. `core/data` is unchanged, as is `core/data/schemas`.
- `:core:domain` (pure Kotlin, no new dependency): `PlantStage` (seed under 15 min, sprout under 25, sapling under 50, mature tree from 50), `GardenRules` with `GardenPlant` and `GardenSnapshot` (one plant per valid completed session id, newest 28 shown, lifetime and hidden counts, appearance from the session id through a fixed SplitMix64 mixer, unreadable count carried), `HistoryRules` with `DailyFocusBucket`, `HistoryEntry` and `HistorySnapshot` (seven local dates ending with today through `LocalDate.minusDays`, attribution to the stored `recordedLocalDate`, legacy undated records in the lifetime totals only, newest first ordering), and `HistoryRules.today(WallClock, ZoneProvider)`. Shared validity and ordering live in the internal `CompletedSessionOrdering`.
- `:feature:garden` (new, same plugins as `:feature:focus`, depends on `:core:domain` only): `GardenUiState` (Loading, Failed, Ready.Empty, Ready.Populated), `GardenViewModel` (maps `FocusSessionRepository.state`, `retry()` calls `FocusSessionRepository.retry()`, `onForegrounded()` calls `completeIfExpired()` when Ready), `GardenRoute` and stateless `GardenScreen`, Canvas plant drawings per stage with variant colors, heights and offsets, a decorative sway that is off with reduced motion, `GardenTestTags`, `GardenSpacing`, and a reduced motion reader repeated from `:feature:focus`.
- `:app`: depends on `:feature:garden` (no destination yet). Manifest gains `android:dataExtractionRules` and `android:fullBackupContent`; `res/xml/data_extraction_rules.xml` and `res/xml/backup_rules.xml` exclude the root, file, database, sharedpref and external domains from cloud backup and device transfer. `allowBackup="false"` is unchanged. No permission was added.
- Architecture check: features are listed in `feature_modules`; each may depend only on `:core:domain`, statically and on its resolved compile classpath (this also tightens `:feature:focus`, which now may not depend on another feature either), must not mention Room, and every module in `settings.gradle.kts` must be known to the script.

## Files changed

- Settings and build: `settings.gradle.kts`, `app/build.gradle.kts`, `feature/garden/build.gradle.kts` (new).
- `:core:domain` main (new): `PlantStage.kt`, `Garden.kt`, `History.kt`, `CompletedSessionOrdering.kt`.
- `:core:domain` tests (new): `PlantStageTest.kt`, `GardenRulesTest.kt`, `HistoryRulesTest.kt`.
- `:feature:garden` main (new): `GardenUiState.kt`, `GardenViewModel.kt`, `GardenScreen.kt`, `PlantArt.kt`, `GardenTestTags.kt`, `GardenSpacing.kt`, `ReducedMotion.kt`, `AndroidManifest.xml`, `res/values/strings.xml`.
- `:feature:garden` tests (new): `GardenViewModelTest.kt`.
- `:app`: `src/main/AndroidManifest.xml`, `src/main/res/xml/data_extraction_rules.xml` (new), `src/main/res/xml/backup_rules.xml` (new), `src/test/.../OfflinePolicyTest.kt` (new).
- Scripts: `.github/scripts/check-architecture.sh`, `.github/scripts/test-check-architecture.sh`.
- Docs: `CLAUDE.md`, `docs/architecture/001-architecture-decision.md`, `docs/verification/README.md`, this record.

## Verification

Run on the workstation with `JAVA_HOME` set to a JDK 17.0.21 and `ANDROID_HOME` set to an Android SDK with platform 36.

| Check | Command | Exit code | Result |
|---|---|---|---|
| Baseline before changes | `./gradlew :core:domain:test testDebugUnitTest assembleDebug` | 0 | `BUILD SUCCESSFUL` |
| Architecture check (static and resolved classpaths) | `bash .github/scripts/check-architecture.sh` | 0 | `Architecture check passed.` |
| Architecture check self test | `bash .github/scripts/test-check-architecture.sh` | 0 | `PASS: all 27 cases met their expectation.` (13 new cases: garden, feature-to-feature and unknown-module rules) |
| Unit tests and debug APK, no cache | `./gradlew testDebugUnitTest assembleDebug --rerun-tasks` | 0 | `BUILD SUCCESSFUL` |
| Domain unit tests and lint | `./gradlew :core:domain:test lintDebug` | 0 | `BUILD SUCCESSFUL`. No lint issue in `:feature:garden`; the `:app` warnings are the version-catalog and `ObsoleteSdkInt` warnings that were there before |
| Merged manifest | read `app/build/intermediates/merged_manifests/debug/processDebugManifest/AndroidManifest.xml` | n/a | The only `uses-permission` is the AndroidX `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` (signature level, from core-ktx). No `INTERNET`. `allowBackup="false"`, `dataExtractionRules` and `fullBackupContent` present |

Unit test counts from the JUnit XML reports (all with 0 failures, 0 errors, 0 skipped): `PlantStageTest` 4, `GardenRulesTest` 16, `HistoryRulesTest` 14, `GardenViewModelTest` 17, `OfflinePolicyTest` 5. Existing suites unchanged and passing: `FocusRulesTest` 21, `RestoreTimingTest` 13, `ActiveSessionTest` 3, `FocusPresetTest` 2, `FocusViewModelTest` 46, the other `:feature:focus` helper tests 22, `InMemoryContractTest` 23, `InMemoryFocusSessionRepositoryTest` 42, `ContrastTest` 4, `ThemeResourcesTest` 2.

Not run:

- `./gradlew connectedDebugAndroidTest` (Room, migration and `:app` Compose tests): no emulator on the workstation. `core/data` did not change, so the Room tests are expected to be unaffected, but that is not verified here. CI runs them.
- Compose UI tests for the Garden screen (layout at 200% font scale, light and dark themes, accessibility semantics, reduced motion): not written in this step (Epic 5 uses `GardenTestTags`). The claims about font scaling, themes and descriptions are by construction only (scrolling grid, wrapping text, `MaterialTheme` roles, one `contentDescription` per plant) and have not been checked on a screen.
- The plant drawings have not been visually reviewed: there is no screenshot.
- A backup or device transfer was not attempted on a device; the exclusion is checked only in the rule files and the merged manifest.
- Physical device run: not done.

## Review findings

None from an agent. Self review: the first `GardenViewModelTest` run failed one test because its fake stamped a completion at epoch 0, which sorts as older than the test records; the fake now stamps a later time. Lint reported three `PluralsCandidate` warnings in the new strings; they were rewritten as plurals.

## Manual interventions

None.

## Known limitations

- The Garden is not reachable from the app until navigation (Epic 4) lands.
- `GardenSpacing` and the reduced motion reader repeat code from `:feature:focus`; see the decision record for when `:core:designsystem` takes them.
- Ordering by record time follows the wall clock. If the user moves the clock back, a newer session can sort below an older one. Session ids still break ties deterministically.

## Verdict

PASS for build, unit tests, lint and the architecture checks on the workstation. NOT RUN for instrumented tests, Compose UI tests and device checks.

Approved by:
