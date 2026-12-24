# FG-08: Garden plant detail, milestones and accessibility polish

Date: 2026-12-24
App commit: branch `feat/fg-08-garden-polish-a11y`, based on `beta` at 8a7fd68. The results below are for the tree committed in this PR.
Toolkit commit: the clone used in this session is at 6126e977a1af71caa24653e8ae47a6ba87b6224d (plugin `agent-toolkit-for-android`, version 0.2.0-rc.1), not 527d975. CLAUDE.md now records both (see Known limitations).
Claude Code version: not recorded (the `claude` CLI was not on PATH in the session).
Claude model: claude-opus-5-5

## Capability invoked

Skills (plugin `agent-toolkit-for-android`), applied while designing and writing the change:

- `android-ui-engineering`: screen plan, states, bound handlers.
- `jetpack-compose`: stateless screen, hoisted selection, `Modifier` placement, previews.
- `material3`: `ModalBottomSheet`, `Card`, `LinearProgressIndicator`, `FilledTonalButton`, theme roles only.
- `android-accessibility`: content descriptions, merged semantics, live regions, 48 dp targets, 200% font, reduced motion.
- `jetpack-compose-performance`: audit categories, lazy keys and `contentType`, no `@Immutable` on models that hold lists.
- `compose-ui-testing-patterns`: the Compose UI tests and the `aat ui-test` request.

Agents (read only, output recorded below):

- `agent-toolkit-for-android:ui-impl`: file-by-file plan.
- `agent-toolkit-for-android:ui-test-writer`: test design and pitfalls.
- `agent-toolkit-for-android:android-reviewer`: diff review, verdict changes_requested; the fixes are listed below.
- `agent-toolkit-for-android:mobile-performance-reviewer`: Compose performance review.

Toolkit gate: `python3 -I -B <toolkit clone>/scripts/aat.py ui-test --root=<app repo> --input docs/verification/evidence/FG-08/ui-test-request.json --format json` ran, with exit 1 (see Verification).

Highest evidence level reached: 4 (Android build verified). Gradle, JVM unit tests and lint ran on the workstation. The instrumented tests were compiled but not run: no emulator was used, by instruction. No physical device and no TalkBack run.

## Design summary

- `:core:domain` (pure Kotlin, nothing stored, schema unchanged at version 2):
  - `GardenMilestone`: FIRST_SPROUT 1, BUDDING_PATCH 5, THRIVING_GROVE 10, FULL_BED 28 (= `GardenRules.MAX_VISIBLE_PLANTS`).
  - `GardenMilestones.progress(lifetimePlantCount)` returns a `MilestoneProgress` with reached, latest, next, plants to next and the fraction from the last threshold to the next.
  - `PlantSpecies`: Fern, Willow, Poppy and Cherry, taken from the appearance variant, so it comes from the session id alone.
  - `PlantDetails.detailFor`: a `PlantDetail` whose plant number is `lifetimePlantCount - index` in the newest-first list, so the oldest plant is 1 and older plants that are not shown still count.
- `:feature:garden`:
  - `GardenUiState.Ready.Populated` gains `selectedPlant: PlantDetail?`, plus `milestones` and `shownStageCounts`, both computed once in the class body. `GardenUiState.withSelection`.
  - `GardenViewModel` keeps the selected session id in `SavedStateHandle`, with `onPlantSelected` and `onDetailDismissed`. It derives the garden once per repository snapshot; a selection only copies the state, so the plant list keeps its identity.
  - Plant cells are clickable buttons. They have the click label "Show plant details" and keep their single spoken sentence. `clickable` comes before `clearAndSetSemantics`, so the action and the role survive.
  - `PlantDetailSheet` uses a Material 3 `ModalBottomSheet` (`skipPartiallyExpanded`). With reduced motion it uses a `Dialog` with the same content and no slide. A Close button of at least 48 dp is guarded against a double dismissal. Scrim, swipe and Back go through `onDismissRequest`.
  - `PlantDetailContent` is public and stateless and scrolls. Each label and value row is one spoken item ("Stage: Sapling").
  - `MilestoneCard` shows the latest milestone, the next one with the plants left, a static progress bar with a description, and one row per milestone. Each row reads as one sentence, for example "Budding Patch, 5 plants, Reached", and is marked by a word and a check mark, not by color alone.
  - Loading and Error are each one merged item in a polite live region. Loading draws no spinner with reduced motion. Error adds a hint that sessions are still saved, plus a "close and reopen" hint when retry is not possible. Retry has a description and a minimum width of 48 dp.
  - The empty garden names the first milestone.
  - `GardenSpacing.kt` and `ReducedMotion.kt` are unchanged, so the three-copy rule for shared helpers is not triggered.
- No module or dependency change, and no `:app` main change.

## Files changed

- `:core:domain`: `GardenMilestone.kt` (new) and `PlantDetail.kt` (new). Tests (new): `GardenMilestoneTest.kt` and `PlantDetailTest.kt`.
- `:feature:garden`: `GardenScreen.kt`, `GardenUiState.kt`, `GardenViewModel.kt`, `GardenTestTags.kt`, `MilestoneCard.kt` (new), `PlantDetailSheet.kt` (new) and `res/values/strings.xml`. Tests: `GardenViewModelTest.kt`.
- `:app` instrumented tests: `GardenScreenTest.kt` (now an activity rule, 34 cases: 20 new, one changed) and `SeededNavigationTest.kt` (passes a `SavedStateHandle`).
- Docs: `CLAUDE.md`, `docs/verification/README.md`, this record and `docs/verification/evidence/FG-08/` (the `aat ui-test` request and its sanitized result).

## Verification

Run on the workstation with `JAVA_HOME` set to JDK 17.0.21 and `sdk.dir` set to an Android SDK with platform 36.

| Check | Command | Exit code | Result |
|---|---|---|---|
| Architecture check | `./.github/scripts/check-architecture.sh` | 0 | `Architecture check passed.` |
| Unit tests, lint, instrumented test compile | `./gradlew --no-daemon testDebugUnitTest lintDebug :app:compileDebugAndroidTestKotlin` | 0 | `BUILD SUCCESSFUL` |
| Domain unit tests | `./gradlew --no-daemon :core:domain:test` | 0 | see counts below |
| Toolkit UI gate | `python3 -I -B <toolkit clone>/scripts/aat.py ui-test --root=<app repo> --input docs/verification/evidence/FG-08/ui-test-request.json --format json` | 1 | T03 passed. T05 failed because every Compose UI test is `not_run` (no emulator). T07 reported passed although its tests are `not_run` and no colors were given; this is a toolkit defect, so T07 is not claimed here. Device level: structural. Result: `docs/verification/evidence/FG-08/ui-test-result.json` |

Lint: `:feature:garden` reports no issues. `:app` reports 0 errors and 18 warnings, all build or dependency version notices (`AndroidGradlePluginVersion` 3, `GradleDependency` 6, `NewerVersionAvailable` 8, `ObsoleteSdkInt` 1), the same kinds FG-06 recorded (17), none in FG-08 code.

Unit test counts, from the JUnit XML reports: 307 tests in total, 0 failures, 0 errors.

- `GardenViewModelTest`: 29. The 17 before FG-08 still pass, plus 12 new.
- `GardenMilestoneTest`: 9, new.
- `PlantDetailTest`: 8, new.
- All other `:core:domain` suites: unchanged and passing. These are `GardenRulesTest` 16, `HistoryRulesTest` 19, `FocusRulesTest` 21, `RestoreTimingTest` 13, `PlantStageTest` 4, `ActiveSessionTest` 3 and `FocusPresetTest` 2.

Not run:

- `./gradlew connectedDebugAndroidTest`, including `GardenScreenTest`. It covers:
  - tap to open, then Close or Back to dismiss;
  - the detail fields, a legacy undated plant, and "plant 3 of 30";
  - the sheet with motion;
  - tile semantics;
  - milestones at 3, 9 and 30 plants and on the empty garden;
  - the Loading and Error live regions;
  - 200% font and landscape for the grid, the detail content, the milestones and Retry.

  Instrumented tests were not run on a local emulator, by instruction. They compile (`:app:compileDebugAndroidTestKotlin`), and CI runs them on API 34 (and the gate on API 26, 34 and 36).
- Visual review of the sheet, the dialog and the milestone card: no screenshot was taken.
- TalkBack walkthrough, system font at 200% on a device, right-to-left layout and a physical device: not done.
- Measured performance (Macrobenchmark, `aat perf-record` and `aat perf-compare`): not run, because the project has no benchmark module or baseline profile.

## CI on head a5defd7 and the fix

The first CI run on the PR head a5defd7 was Android CI run 51433537625. Job `build` passed. Job `emulator-launch` (API 34) failed at "Launch smoke check and instrumented tests": `Tests on emulator-5554 - 14 failed: There was 9 failure(s).` 9 of 86 `:app` instrumented tests failed, all in `GardenScreenTest`, so `:app:connectedDebugAndroidTest` failed.

Failing tests and causes:

- `detailShowsStageSpeciesDurationDateAndNumber`, `detailNumbersCountOlderHiddenPlants`, `undatedPlantDetailSaysUnknownDate`, `detailContentAt200PercentFontInLandscapeKeepsCloseReachable`, `sheetWithMotionOpensFromStateAndClosesWithItsCloseButton`, `threePlantsReachFirstSproutAndPointAtBuddingPatch`, `milestonesStayReadableAt200PercentFont` and `milestonesCountLifetimePlantsNotShownOnes`: no node matched the `garden_detail_*` or `garden_milestone_row_*` tag. In `DetailRow` (`PlantDetailSheet.kt`) and `MilestoneRow` (`MilestoneCard.kt`), `.testTag(...)` came after `.clearAndSetSemantics { ... }`. The clearing modifier drops the semantics of the modifiers after it, and the tag with them. Fix: the tag is now set inside the `clearAndSetSemantics` block, as the plant tile already does.
- `loadingWithMotionShowsTheSpinnerInTheSameItem`: `Failed to assert the following: (ProgressBarRangeInfo = ...)` on the tagged Loading node. The maintainer review put this down to tag order. Moving the tag is not enough on its own. `CircularProgressIndicator` applies `progressSemantics()`, which uses `semantics(mergeDescendants = true)`, and a merging child is never merged into a merging parent, so its `ProgressBarRangeInfo` stayed on a separate node. Fix: the spinner's own semantics are cleared, and the Loading column sets `progressBarRangeInfo = Indeterminate` when motion is on (with reduced motion there is no spinner and no progress info, which `loadingIsOneAnnouncedItemAndDrawsNoSpinnerWithReducedMotion` checks). The Loading and Error columns now also put `testTag` before their merging `semantics` modifier, for consistency. The Error tests passed in run 51433537625.

No test was changed or removed. The other `testTag` after `semantics(mergeDescendants = true)` cases (the unreadable-sessions notice in Garden, and two in History that FG-08 did not touch) use a plain merge with no merging child, and their tests passed in that run. They are left as they are.

CI results for the head with this fix: when this record was first written, the fix had been verified locally only by compilation, unit tests and lint (below), not on an emulator. CI later ran it on head 9937a88 (run 51438319995, next section), where the tag and spinner fixes worked.

Local checks on the fix, run on the workstation with JDK 17.0.21:

| Check | Command | Exit code | Result |
|---|---|---|---|
| Architecture check | `./.github/scripts/check-architecture.sh` | 0 | `Architecture check passed.` |
| Unit tests, lint, instrumented test compile | `./gradlew --no-daemon testDebugUnitTest lintDebug :app:compileDebugAndroidTestKotlin` | 0 | `BUILD SUCCESSFUL`; 307 JVM tests, 0 failures, 0 errors; `:feature:garden` lint no issues, `:app` lint 0 errors and 18 warnings (unchanged) |
| Instrumented tests | `./gradlew connectedDebugAndroidTest` | not run | no local emulator, by instruction; CI runs them |

## CI on head 9937a88 and the remaining failure

Android CI run 51438319995 on head 9937a88 (the test-tag and Loading fix of 5ede29a, merged with FG-07), job `emulator-launch` (job 158948880588, API 34): `Starting 86 tests`, `Finished 86 tests`, `There was 1 failure(s)`. 85 of 86 `:app` instrumented tests passed, so the tag and spinner fixes above worked on the emulator.

The one failure:

- `GardenScreenTest > milestonesCountLifetimePlantsNotShownOnes`: `Failed to assert the following: (ContentDescription = 'Reached' (ignoreCase: false))` on node `garden_milestone_row_first_sprout`, whose content description is `[First Sprout, 1 plant, Reached]`. Cause: a test defect, not a production one. Compose's `assertContentDescriptionContains` defaults to `substring = false`, so it needs a value equal to `Reached`, while `MilestoneRow` reads, on purpose, as one sentence (name, threshold, status) so that TalkBack announces the row once.

Fix: the assertion now passes `substring = true`. The match stays case sensitive, so a row that reads "Not reached yet" (lower case "reached") would still fail it. The production semantics of `MilestoneRow` are unchanged. The other FG-08 instrumented assertions were checked for the same pitfall: the other milestone rows and the detail rows use `assertContentDescriptionEquals` with the full sentence, the multi-sentence Error and unreadable-notice texts already pass `substring = true`, and the remaining `assertTextContains` calls without it match a whole text value and passed in run 51438319995. None needed a change.

CI results for the head with this fix: Android CI run 51444926095 on the final PR head d7d0961 succeeded, with jobs `build`, `emulator-launch` and `visual-evidence` all passing. In `emulator-launch` (job 158988217294, API 34), `:app:connectedDebugAndroidTest` finished 86 tests and `:core:data:connectedDebugAndroidTest` finished 83 tests. The JUnit result files in the `focus-garden-emulator-launch` artifact show 0 failures, 0 errors and 0 skipped for both. The release launch smoke printed `OK: release launch smoke passed`.

Local checks on this fix, run on the workstation with JDK 17.0.21:

| Check | Command | Exit code | Result |
|---|---|---|---|
| Architecture check | `./.github/scripts/check-architecture.sh` | 0 | `Architecture check passed.` |
| Unit tests, lint, instrumented test compile | `./gradlew --no-daemon testDebugUnitTest lintDebug :app:compileDebugAndroidTestKotlin` | 0 | `BUILD SUCCESSFUL`; 314 JVM tests in the result files, 0 failures, 0 errors |
| Instrumented tests | `./gradlew connectedDebugAndroidTest` | not run | no local emulator, by instruction; CI runs them |

## Review findings

- `ui-impl`:
  - Use a `Dialog` when reduced motion is on, because the sheet's slide cannot be switched off. Adopted.
  - Show no spinner with reduced motion. Adopted.
  - Merge Loading into one item and give Error without Retry an explanation. Adopted.
  - Say "Unknown date", as History does. Adopted.
  - Leave `GardenSpacing` and `ReducedMotion` alone (the three-copy rule). Adopted.
  - It suggested keeping the selection in `rememberSaveable`. Not adopted: it lives in the ViewModel's `SavedStateHandle` instead, so it is unit tested.
- `ui-test-writer`:
  - The sheet and dialog windows take their density from the device, so the 200% case draws `PlantDetailContent` inline. Adopted.
  - The read-only test broke once plants became tappable. Changed.
  - Wait with `waitUntil`, never sleep. Adopted.
  - Test with a hoisted state host. Adopted.
- `android-reviewer` (changes_requested). Fixed:
  - Back key flakiness: the test now waits until the activity has lost window focus.
  - The default `SavedStateHandle` parameter was removed.
  - A double tap on Close is guarded.
  - Milestones and stage counts are now computed once.
  - The duplicate progress semantics were removed.
  - Expected dates are built with the device locale.
  - Milestone row tags were renamed to `garden_milestone_row_*`.
  - This record was added.

  Not changed: a saved id for a plant that is no longer shown is kept, because the detail is not shown for it, and it reopens after a Failed then Ready sequence. That behavior is tested.
- `mobile-performance-reviewer`. Fixed:
  - A selection no longer rebuilds the garden; the plant list instance is kept, and a unit test checks that.
  - `remember` is used for milestones and stage counts.

  Open, and needing measurement first: per-frame `Path` allocation in the sway drawing (`drawWithCache`).

  Prerequisite gaps reported: no R8 release build, no Baseline Profile and no benchmark module. Release is not built yet.

## Manual interventions

- `JAVA_HOME` was pointed at a JDK 17 found on the workstation, because the default JDK path in `~/.gradle/gradle.properties` did not exist.

## Known limitations

- The Compose UI tests first ran in CI on a5defd7 and 9 failed (see "CI on head a5defd7 and the fix"). On 9937a88 (run 51438319995) 85 of 86 passed; the one failure was a test assertion defect, fixed after that run (see "CI on head 9937a88 and the remaining failure"). On the head with that fix, d7d0961 (run 51444926095, API 34), all 86 `:app` and 83 `:core:data` instrumented tests passed.
- The expected strings assume an English device locale, as the existing Garden tests already do.
- With motion on, the sheet slides as the system animator scale allows. Only the reduced-motion path (`Dialog`) is known to have no slide.
- Toolkit drift: CLAUDE.md recorded only revision 527d975 under the plugin name `android-agent-toolkit`, but the session loaded `agent-toolkit-for-android` from a clone at 6126e97. This was logged as a toolkit defect outside the repo. CLAUDE.md now also records the 6126e97 clone used for FG-08.

## Verdict

PASS for levels 1 to 4 (build, unit tests, lint, architecture). Instrumented tests: FAILED on a5defd7 (9 of 86, run 51433537625); FAILED on 9937a88 (1 of 86, run 51438319995, a test assertion defect); PASSED on d7d0961 with the assertion fix (86 of 86 `:app` and 83 of 83 `:core:data`, run 51444926095, API 34 emulator). NOT RUN for a physical device and TalkBack.
Approved by: pending maintainer review.
