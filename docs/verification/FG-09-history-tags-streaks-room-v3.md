# FG-09: Session tags, streaks, History filters, share summary and Room v3

Date: 2026-12-24
App commit: branch `feat/fg-09-history-tags-streaks-room-v3`, from `beta` at 8a7fd68. The results below are for the commits in this PR. The final reviewed head was 063a118. PR #18 was squash-merged into `beta` as a47447f (see "PR #18 heads after f238780 and the final CI result").
Toolkit commit: plugin loaded from the local clone at `6126e97` (CLAUDE.md still records `527d975`, see "Known limitations")
Claude Code version: not recorded (the CLI was not on PATH in the session shell)
Claude model: claude-opus-5-5

## Capability invoked

Developed with Claude using android-agent-toolkit.

- Skills (loaded and applied): `agent-toolkit-for-android:room`, `offline-first`, `feature-vertical-slice`, `viewmodel-stateflow`, `coroutines-patterns`, `kotlin-api-design`, `hilt-di`, `modularization`.
- Agents (invoked, read only): `agent-toolkit-for-android:room-migration-planner`, `android-agent-toolkit:android-architect`, `agent-toolkit-for-android:unit-test-writer`.

Highest evidence level reached: 4 (Android build verified). Gradle builds, JVM unit tests and lint ran on the workstation (JDK 17.0.21, Android SDK 36). The instrumented tests were compiled but not run: no emulator was started, by instruction. No physical device, no TalkBack run.

## Design summary

- `:core:domain`: `FocusTag` (`GENERAL` default, `DEEP_WORK`, `STUDY`, `READING`, `CREATIVE`) on `ActiveSession` and `CompletedSession`; `FocusRules.start(..., tag)` and `complete` copies it; `FocusSessionRepository.startSession(preset, tag = FocusTag.DEFAULT)`. `HistoryRules.streaks` with `FocusStreaks` (current run ends today, or yesterday while today is empty; best = longest run; undated rows and rows dated after today do not count). `HistoryDateWindow` (7, 30 days, all; an undated row is only in All) and `HistoryFilter` (window and optional tag), `HistoryRules.filter`. `HistorySummary` (structured, capped at 50 session lines, ISO dates) with `toPlainText(HistorySummaryLabels)`; `HistorySummaryLabels.English` is the fallback.
- `:core:data`: schema version 3. `MIGRATION_2_3` adds `tag INTEGER NOT NULL DEFAULT 1` to `active_session` and `completed_session` (`ALTER TABLE`, no row rewritten, slot triggers kept and re-asserted with `IF NOT EXISTS`). `StoredCodes` tag codes 1 to 5; an unknown code reads as General. Both repositories pass the tag. `3.json` exported by the build and committed.
- `:feature:focus`: a labelled "Tag (optional)" single choice chip row (reusing `PresetChip`, radio button role, state description, at least 48 dp, wraps in a `FlowRow`) under the presets in portrait and in the right column in landscape. The ViewModel passes the chosen tag to `startSession`; an active session shows its own stored tag and the chips are disabled.
- `:feature:history`: streak card; date window (7D, 30D, All, spoken as words) and tag filter chips over the session list, kept in `SavedStateHandle`; each row shows its tag; a no-match message with "Show all sessions" that is distinct from the empty history; a Share summary button. `HistoryRoute` builds the text with `ResourceSummaryLabels` (string resources) and opens `Intent.createChooser(ACTION_SEND, text/plain)`. No permission, file, `FileProvider` or network. Totals, streaks and the seven day chart are never filtered.
- No new module, no new dependency, no change to `:app` bindings or the manifest.

## Agent advice and how it was used

- `room-migration-planner`: write `DEFAULT 1` unquoted to match `@ColumnInfo(defaultValue = "1")` (done); map unknown and zero tag codes to General rather than unreadable, because a tag affects no credit (done, documented in `StoredCodes`); test 2 to 3, 1 to 2 to 3, triggers after 2 to 3, a migrated file through the real builder and a fresh v3 database (all added to `MigrationTest`).
- `android-architect`: no boundary violation. Followed: update the decision record first (done, "Tags, streaks, filters and summary"), keep `MIGRATION_2_3` `internal`, keep the tag column on the active table too, do not touch the spacing helpers (so the `:core:designsystem` trigger did not fire). Partly followed: it advised against English text in `:core:domain`. The story asks for the generator in `:core:domain`, so the domain builds the summary and its text, and its words come from `HistorySummaryLabels`, which the History screen implements with string resources.
- `unit-test-writer`: the proposed cases were written, including the rule that rows dated after today count for neither streak. One difference: the default filter is All, not 7D, so the list looks the same as before FG-09 until the user picks a filter.

## Files changed

- `:core:domain` main: `FocusTag.kt` (new), `HistorySummary.kt` (new), `ActiveSession.kt`, `CompletedSession.kt`, `FocusRules.kt`, `FocusSessionRepository.kt`, `History.kt`. Tests: `FocusTagTest.kt`, `HistoryStreaksTest.kt`, `HistoryFilterTest.kt`, `HistorySummaryTest.kt` (new); test fixtures `FocusRepositoryContractTest.kt` (four tag cases, run against both repositories).
- `:core:data` main: `room/StoredCodes.kt`, `room/ActiveSessionEntity.kt`, `room/CompletedSessionEntity.kt`, `room/FocusDatabase.kt`, `room/Migrations.kt`, `RoomFocusRepository.kt`, `InMemoryFocusSessionRepository.kt`; schema `schemas/.../3.json` (new). Tests: `room/StoredTagCodesTest.kt` (new); instrumented `MigrationTest.kt`, `FocusDaoTest.kt`.
- `:feature:focus`: `FocusUiState.kt`, `FocusViewModel.kt`, `FocusScreen.kt`, `FocusTestTags.kt`, `res/values/strings.xml`; test `FocusViewModelTest.kt`.
- `:feature:history`: `HistoryUiState.kt`, `HistoryViewModel.kt`, `HistoryScreen.kt`, `HistoryTestTags.kt`, `ShareSummary.kt` (new), `res/values/strings.xml`; test `HistoryViewModelTest.kt`.
- `:feature:garden`: test fake signature only (`GardenViewModelTest.kt`).
- `:app` instrumented tests: `FocusScreenTestHost.kt`, `FocusScreenLayoutTest.kt`, `FocusScreenAccessibilityTest.kt`, `HistoryScreenTest.kt`, `SeededNavigationTest.kt`.
- Docs: `CLAUDE.md`, `docs/architecture/001-architecture-decision.md`, `docs/verification/README.md`, this record.

## Verification

Run on the workstation with `JAVA_HOME` set to JDK 17.0.21 and `sdk.dir` (git-ignored `local.properties`) set to an Android SDK with platform 36.

| Check | Command | Exit code | Result |
|---|---|---|---|
| Architecture check | `./.github/scripts/check-architecture.sh` | 0 | "Architecture check passed." |
| Architecture check self test | `./.github/scripts/test-check-architecture.sh` | 0 | "PASS: all 37 cases met their expectation." |
| Unit tests, lint, instrumented test compilation | `./gradlew --no-daemon testDebugUnitTest lintDebug :app:compileDebugAndroidTestKotlin :core:data:compileDebugAndroidTestKotlin` | 0 | BUILD SUCCESSFUL. JVM tests: `:app` 11, `:core:data` 83, `:feature:focus` 79, `:feature:garden` 17, `:feature:history` 43, all passed, 0 skipped |
| Domain unit tests | `./gradlew --no-daemon :core:domain:test --rerun-tasks` | 0 | 116 tests, 0 failures (not part of `testDebugUnitTest`, a pure JVM module) |
| Lint | part of the Gradle command above | 0 | `:core:data`, `:feature:focus`, `:feature:garden`, `:feature:history`: no issues. `:app`: 0 errors, 18 warnings, all version notices (`AndroidGradlePluginVersion`, `GradleDependency`, `NewerVersionAvailable`, `ObsoleteSdkInt`), the same kinds as the 17 recorded in FG-06; none from FG-09 code |
| Room schema export | the build above, then `git status --porcelain core/data/schemas` | 0 | Only the new `3.json`, committed; `1.json` and `2.json` unchanged. `3.json` has `tag INTEGER NOT NULL DEFAULT 1` in both session tables |
| Offline policy | `OfflinePolicyTest` in `:app` unit tests | 0 | Passed: still no network permission, backup exclusions unchanged |
| Instrumented tests (`MigrationTest` 2 to 3 and 1 to 3, `FocusDaoTest`, `HistoryScreenTest`, `FocusScreenLayoutTest`, `FocusScreenAccessibilityTest`, `SeededNavigationTest`) | `./gradlew connectedDebugAndroidTest` | not run | No emulator was started on the workstation, by instruction. Compiled only; CI (`emulator-launch`, API 34) runs them |
| Emulator gate (API 26, 34, 36) | `emulator-gate.yml` | not run | Runs on PRs into `develop` and `main`, and on PRs into `beta` that change the gate files; this PR does not change them |

## Review findings

No separate review agent was run. The three agents above reviewed the plan before the code; their findings are listed under "Agent advice".

## Manual interventions

None on a device. During development: a HistoryScreen test that called `setContent` twice was replaced by two separate tests, and the read-only test was changed to check clickables at each scroll position of the lazy list.

## CI fix after the beta merge (run 51456362463)

CI run 51456362463 (job emulator-launch 159010295437, API 34, head 708c5b5) ran 96 `:app` instrumented tests; 2 failed. Fixed as follows:

- `FocusScreenMotionTest.aCompletionThatIsAlreadyThereOnFirstCompositionDoesNotPlay` ("focus_celebration is not displayed"): the FG-09 tag row sits above the ring, so in the 360 x 640 dp portrait host the sprout is below the fold of the scrolling column. The test now calls `performScrollTo()` before `assertIsDisplayed()`; it still asserts no start and growth 1.
- `HistoryScreenTest.aFilterWithoutMatchesSaysSoAndOffersToClearIt` (text not found): the `NO_MATCH` column was not a merged semantics node, so its own node had no text. `NoMatch` now uses `semantics(mergeDescendants = true)`, so the message is one node (one unit for screen readers too); the clickable Clear filters button stays its own node.

Local: `.github/scripts/check-architecture.sh` exit 0; `./gradlew --no-daemon testDebugUnitTest lintDebug :app:compileDebugAndroidTestKotlin :app:assembleDebug` exit 0 (BUILD SUCCESSFUL). The two tests have not yet been seen passing on an emulator; CI runs them.

## Visual evidence fix (run 51467131458)

Android CI run 51467131458 (head 6f968f3): `build` and `emulator-launch` passed, `visual-evidence` (job 159046830269) failed in two configurations of the "after" capture. The "before" capture (base `beta`) passed all of them.

- `font2 running: FAILED (session did not start)`: at font scale 2.0 in portrait the tag label and chips above the ring pushed Start to the bottom of the scrolling column, mostly behind the bottom navigation bar. The capture script tapped the centre of the visible sliver (540, 2087) and no session started.
- `font2-landscape: FAILED (start control focus_start not found after 3 scroll gestures)`: in landscape the right column ended at y 744 (content area to 807) with the tag row cut off and Start below it. The script's swipe starts at y 810, which is on the navigation bar (807 to 1080) in the diagnostics dump, so it never scrolled the column.

Root cause: Start sat at the end of the scrolling content, after the new tag group, so at 200% font scale it was below the window and reaching it relied on scrolling.

Fix (UI only, `capture-screens.sh` and the workflow unchanged): `FocusScreen` now splits each arrangement into scrolling content (title, presets, tags, ring in portrait, sprout, notices; `FocusTestTags.CONTENT`) and a pinned action area under it (session status, the completion line and the controls; `FocusTestTags.ACTIONS`). The content column takes `weight(1f, fill = false)`, so with room to spare the layout looks as before. The action area is capped at 60% of the window height and scrolls on its own only in a window too short for it, so it can never push the presets and tags out entirely. The tag feature is unchanged. New tests in `FocusScreenLayoutTest` check that Start (idle), the status and Pause (running) and the completion line, Start and Done (completed) lie entirely inside the window and the pinned area with no scrolling, at 200% in the 360 x 640 and 400 x 260 dp hosts and in hosts about the size of the CI emulator's content area (411 x 810 and 914 x 307 dp), and that a tag chip still scrolls into view and works while Start stays pinned.

| Check | Command | Exit code | Result |
|---|---|---|---|
| Architecture check | `./.github/scripts/check-architecture.sh` | 0 | "Architecture check passed." |
| Unit tests, lint, instrumented test compilation, debug APK | `./gradlew --no-daemon testDebugUnitTest lintDebug :app:compileDebugAndroidTestKotlin :app:assembleDebug` | 0 | BUILD SUCCESSFUL. JVM tests: `:app` 21, `:core:data` 83, `:feature:focus` 79, `:feature:garden` 29, `:feature:history` 43, 0 failures, 0 skipped. `:feature:focus` lint: no issues |
| New and changed `FocusScreenLayoutTest` tests | `./gradlew connectedDebugAndroidTest` | not run | No emulator on the workstation, by instruction. Compiled only; CI (`emulator-launch`, API 34) runs them |
| Visual evidence at font scale 2.0, portrait and landscape | `visual-evidence` job | not run | Runs in CI on the push; not yet seen passing. No screenshot of the new layout has been reviewed |

## Phone landscape completion test fix (run 51474763855)

Android CI run 51474763855 (head b3b1555), `emulator-launch` job 159072558707 (API 34, profile `pixel_6`): 1 of 105 `:app` instrumented tests failed, `FocusScreenLayoutTest.completionIsVisibleWithoutScrollingAt200PercentPhoneLandscape` ("The component with TestTag = 'focus_done' is not displayed!"). The completion line and Start passed the same check just before it.

Root cause, a test host defect: the state was right (`TestStates.completed(10L)` is `COMPLETED`, so `Controls` shows Start and Done), but the host was not phone landscape. `createComposeRule` runs in the emulator's portrait window, 411 dp wide on `pixel_6`. `FocusScreenTestHost` drew the screen in `Box(Modifier.size(914.dp, 307.dp))`, and `size` is clamped to the incoming constraints, so the host was laid out 411 x 307 dp. That is still wider than tall, so `FocusScreen` chose the landscape arrangement, but after the 24 dp padding and the ring (half the width, about 181 dp) the column for the actions was only about 158 dp wide. At 200% the completion line wrapped onto several lines and Start and Done wrapped onto separate rows. That is more than the 60% cap (about 155 dp of 259 dp), so Done sat below the pinned area's viewport, entirely clipped. The idle and running PhoneLandscape tests passed only because a single button fits even in that narrow column. In a real 914 dp wide phone landscape window the column is about 600 dp wide, and the line, Start and Done fit on one line and one row.

Fix:

- Test host: `FocusScreenTestHost` now wraps the screen in `DeviceConfigurationOverride.ForcedSize(DpSize(width, height))` (Compose ui-test 1.9.5). It lays the content out at exactly the requested size in dp and lowers the density only when the size does not fit the window, so the portrait and 400 x 260 hosts keep the device density and their dp touch target assertions. `FocusScreenLayoutTest.show` now asserts that the host was laid out at the requested size (within 1 dp), so a clamped host fails loudly instead of testing a different window. The test's assertions (completion line, Start and Done entirely inside the window and the pinned area without scrolling) are unchanged.
- UI hardening: in landscape the pinned actions may take up to 75% of the height (`ACTIONS_MAX_HEIGHT_FRACTION_LANDSCAPE`), up from 60%. The ring sits beside the column there and stays visible, so the scrolling content can give up more room. In phone landscape at 200% that leaves space for a completion line that wraps onto a second line (for example a longer translation) above Start and Done. Portrait keeps 60%, since its ring scrolls with the content. Start stays pinned in both orientations.

| Check | Command | Exit code | Result |
|---|---|---|---|
| Architecture check | `./.github/scripts/check-architecture.sh` | 0 | "Architecture check passed." |
| Unit tests, lint, instrumented test compilation, debug APK | `./gradlew --no-daemon testDebugUnitTest lintDebug :app:compileDebugAndroidTestKotlin :app:assembleDebug` | 0 | BUILD SUCCESSFUL. JVM tests: `:app` 21, `:core:data` 83, `:feature:focus` 79, `:feature:garden` 29, `:feature:history` 43, 0 failures, 0 skipped |
| `FocusScreenLayoutTest` with the forced size host | `./gradlew connectedDebugAndroidTest` | not run | No emulator on the workstation, by instruction. Compiled only; CI (`emulator-launch`, API 34) runs it |
| Visual evidence job 159072559142 of run 51474763855 | `visual-evidence` job | not run | Still in progress when this fix was pushed; its result was not checked |

## CI on head f238780 (run 51478811702)

Android CI run 51478811702 on head f238780 (`f238780cc6c524c16ccbf1fd2c9f4ecb430cdb71`), event `pull_request`, concluded success: `build` (job 159086111871), `emulator-launch` (job 159086111755, API 34) and `visual-evidence` (job 159086111545) all passed. Counts read from the `emulator-launch` job log (`gh api --allow-escape-sequences repos/synchz/focus-garden-android/actions/jobs/159086111755/logs`):

| Check | Result |
|---|---|
| `:core:data:connectedDebugAndroidTest` | "Starting 94 tests on emulator-5554 - 14", "Finished 94 tests"; the Gradle invocation (`--continue`) ended "BUILD SUCCESSFUL in 4m 29s", so 0 failed |
| `:app:connectedDebugAndroidTest` | "Starting 105 tests on emulator-5554 - 14", last progress line "Tests 103/105 completed. (0 skipped) (0 failed)", "Finished 105 tests", same BUILD SUCCESSFUL |
| Process death smoke | "Process death smoke check passed (strict background kill scenario)." and "(force-stop scenario)." |
| Release launch smoke | "OK: release launch smoke passed" |

The log line "adb: device offline" appears only while the emulator booted (the runner's `sys.boot_completed` polling), before any test.

Emulator gate run 51478811719 on the same head: job `scope` passed and job `emulator-gate` (API 26, 34, 36 matrix) was skipped, because this PR into `beta` changes no gate file. So the gate matrix has not run for FG-09.

Toolkit used for this round: the plugin `agent-toolkit-for-android` from the local clone `/workspace/personal-repos/android-agent-toolkit/repo`, `git rev-parse HEAD` = `6126e977a1af71caa24653e8ae47a6ba87b6224d` (`6126e97`), version `0.2.0-rc.1` in its `.claude-plugin/plugin.json`.

## PR #18 review fixes (B01, N01, N03)

- B01 (countdown hidden at 200%): in portrait at 200% font scale the ring scrolls with the content and can sit below the visible part, so the pinned area showed "Session running" or "Paused" without the time. `FocusScreen` now tracks whether the ring's digits (`focus_remaining`) are entirely on screen (`onGloballyPositioned`: `boundsInRoot`, which the scroll viewport and the window clip, against the unclipped size). While a session is running or paused and they are not, the pinned status line shows a compact mm:ss copy (`FocusTestTags.PINNED_REMAINING`, `focus_pinned_remaining`) beside the status, or under it when the line is too narrow. It is not a live region and is read as the ring's words (changing at most once a minute). It cannot flicker: showing it only shrinks the viewport of digits that are already cut off, and hiding it (once they are fully in view) only grows the viewport. The ring's own `focus_remaining` text is unchanged, so the CI smoke scripts that read it are unaffected. Presets, tags and the pinned actions are unchanged; Start stays pinned.
- N01: `FocusScreenLayoutTest.assertFullyVisibleWithoutScrolling` now takes the node's unclipped bounds (`positionInRoot` and `size`) and checks both axes against the window and the visible (clipped) pinned area.
- N03: `ShareSummaryIntentTest` (new, `:app` instrumented, since `Intent` is a stub in JVM tests and CI runs instrumented tests only for `:app` and `:core:data`) checks that the chooser is `ACTION_CHOOSER` with the chooser title and wraps an `ACTION_SEND` of type `text/plain` with the summary as `EXTRA_TEXT` and the subject as `EXTRA_SUBJECT`, and no data URI, stream, URI grant or component. `ShareSummary` is now public for that test.
- Tests added in `FocusScreenLayoutTest`: running and paused countdown visible without scrolling at 200% in `Portrait`, `Landscape`, `PhonePortrait` and `PhoneLandscape` (8 tests; each also checks the pinned copy is there exactly when the digits are cut off, that it is in the pinned area, not live and read as the ring's words, that status and Pause or Resume stay pinned, and that presets, tags and Cancel stay reachable), the pinned copy going once the ring is scrolled into view, no pinned copy when idle or completed, and no duplicate at normal font scale.
- Files changed: `feature/focus/.../FocusScreen.kt`, `FocusTestTags.kt`; `feature/history/.../ShareSummary.kt`; `app/src/androidTest/.../FocusScreenLayoutTest.kt`, `ShareSummaryIntentTest.kt` (new); this record.

| Check | Command | Exit code | Result |
|---|---|---|---|
| Architecture check | `./.github/scripts/check-architecture.sh` | 0 | "Architecture check passed." |
| Unit tests, lint, instrumented test compilation, debug APK | `./gradlew --no-daemon testDebugUnitTest lintDebug :app:compileDebugAndroidTestKotlin :app:assembleDebug` | 0 | BUILD SUCCESSFUL. JVM tests: `:app` 21, `:core:data` 83, `:feature:focus` 79, `:feature:garden` 29, `:feature:history` 43, 0 failures, 0 skipped. Lint: `:feature:focus` and `:feature:history` no issues, `:app` 18 version notice warnings as before |
| Script syntax | `bash -n .github/scripts/*.sh` | 0 | No script changed |
| New and changed instrumented tests | `./gradlew connectedDebugAndroidTest` | not run | No emulator on the workstation, by instruction. Compiled only; CI (`emulator-launch`, API 34) runs them on the push |
| Visual evidence of the pinned countdown | `visual-evidence` job | not run | Runs in CI on the push; no screenshot of the new line has been reviewed |

## PR #18 heads after f238780 and the final CI result

CI results of the later PR #18 heads, read with `gh run view`. "No run recorded" means no run of that workflow was found for the head (`gh run list --commit`). Every emulator gate run below passed with only its `scope` job: the `emulator-gate` matrix (API 26, 34, 36) was skipped each time, because PR #18 changes no gate file.

| Head | Change | Android CI | Emulator gate |
|---|---|---|---|
| 0e42583 | review fixes: remaining time visible at 200% font scale | no run recorded | no run recorded |
| 232f30b | merge `beta` after FG-13 | [51488000235](https://github.com/synchz/focus-garden-android/actions/runs/51488000235) cancelled (attempt 4; `build` and `emulator-launch` success, `visual-evidence` cancelled) | [51488000237](https://github.com/synchz/focus-garden-android/actions/runs/51488000237) success |
| 4eff809 | merge `beta` after FG-10 | no run recorded | no run recorded |
| 8c8cb9a | merge `beta` after FG-11 | [51525506318](https://github.com/synchz/focus-garden-android/actions/runs/51525506318) failure, attempt 2 (`build` and `visual-evidence` success; `emulator-launch` failure: start button not found, launcher ANR dialog) | [51525506276](https://github.com/synchz/focus-garden-android/actions/runs/51525506276) success |
| 0ef0613 | merge `beta` after FG-12 | [51538172667](https://github.com/synchz/focus-garden-android/actions/runs/51538172667) success | [51538172686](https://github.com/synchz/focus-garden-android/actions/runs/51538172686) success |
| 5b4d242 | merge `beta` after FG-14 | [51541637169](https://github.com/synchz/focus-garden-android/actions/runs/51541637169) cancelled (`build` and `emulator-launch` success; `visual-evidence` cancelled at its 45 min limit) | [51541637240](https://github.com/synchz/focus-garden-android/actions/runs/51541637240) success |
| 62fa6be | bounded adb calls in the capture script | [51549828666](https://github.com/synchz/focus-garden-android/actions/runs/51549828666) success | [51549828649](https://github.com/synchz/focus-garden-android/actions/runs/51549828649) success |
| 4739bfd | `fresh_app` fails when clearing fails (B02) | [51555290801](https://github.com/synchz/focus-garden-android/actions/runs/51555290801) cancelled when superseded (all jobs cancelled) | [51555290672](https://github.com/synchz/focus-garden-android/actions/runs/51555290672) success |
| af608ce | retry read-only adb calls only; exit 137 test | [51556339760](https://github.com/synchz/focus-garden-android/actions/runs/51556339760) failure, attempt 2 (`build` and `emulator-launch` success; `visual-evidence` failure: `am start -W` timed out) | [51556339751](https://github.com/synchz/focus-garden-android/actions/runs/51556339751) success |
| 8cb0987 | one more start after a timed out `am start -W` | [51562864186](https://github.com/synchz/focus-garden-android/actions/runs/51562864186) success | [51562864164](https://github.com/synchz/focus-garden-android/actions/runs/51562864164) success |
| a02dddc | check for an app ANR or crash dialog before restarting (B03) | [51566835697](https://github.com/synchz/focus-garden-android/actions/runs/51566835697) success | [51566835715](https://github.com/synchz/focus-garden-android/actions/runs/51566835715) success |
| 063a118 | fail closed when the focused window cannot be read (B03 edge case) | [51571410343](https://github.com/synchz/focus-garden-android/actions/runs/51571410343) success | [51571410490](https://github.com/synchz/focus-garden-android/actions/runs/51571410490) success |

Final reviewed head 063a118, Android CI run [51571410343](https://github.com/synchz/focus-garden-android/actions/runs/51571410343) (event `pull_request`): `build`, `emulator-launch` (API 34) and `visual-evidence` all passed. From the `emulator-launch` log: `:core:data:connectedDebugAndroidTest` "Finished 96 tests"; `:app:connectedDebugAndroidTest` last progress line "Tests 143/146 completed. (2 skipped) (0 failed)" and "Finished 148 tests" (Gradle's count includes the 2 skipped `DemoScreenshotTest` cases, as on earlier runs); "OK: release launch smoke passed". The JUnit XML of the `focus-garden-emulator-launch` artifact agrees: `:app` 146 test cases, 0 failures, 0 errors, 2 skipped (`DemoScreenshotTest`, which runs only with `fgScreenshots=true`); `:core:data` 96, 0 failures, 0 errors, 0 skipped. The tests added for the review fixes are among them: `FocusScreenLayoutTest` 35 cases and `ShareSummaryIntentTest` 2, all passed; `MigrationTest` 10 passed in `:core:data`. Emulator gate run [51571410490](https://github.com/synchz/focus-garden-android/actions/runs/51571410490): `scope` passed, matrix skipped.

PR #18 was squash-merged into `beta` as a47447f. The `beta` push run [51576487756](https://github.com/synchz/focus-garden-android/actions/runs/51576487756) on a47447f passed `build` and `emulator-launch` (`:core:data` "Finished 96 tests", `:app` "Finished 148 tests" with 2 skipped and 0 failed in the last progress line, release launch smoke passed); `visual-evidence` is skipped on push events.

## Known limitations

- The instrumented tests, including the 2 to 3 migration tests, ran in CI on head f238780 (run 51478811702, API 34: `:core:data` 94 and `:app` 105, 0 failed). The tests added for the PR #18 review fixes ran on the final reviewed head 063a118 (Android CI run [51571410343](https://github.com/synchz/focus-garden-android/actions/runs/51571410343), API 34: `:core:data` 96 and `:app` 146 with 2 skipped, 0 failed; see above). The emulator gate matrix (API 26, 34, 36) was skipped for this PR: its runs, up to [51571410490](https://github.com/synchz/focus-garden-android/actions/runs/51571410490) on 063a118, passed the `scope` job only.
- Not visually reviewed: the chip rows at 200% font scale and in landscape are covered by Compose tests (reachable, at least 48 dp), not by screenshots.
- The share sheet itself (system UI) is not tested; the tests check the Share button reports a tap, the ViewModel builds the right summary and the chooser intent carries it (`ShareSummaryIntentTest`, 2 tests, passed in CI run 51571410343 on 063a118). No physical device and no TalkBack run.
- An active row with an unknown tag code is rewritten with code 1 (General) on its next change; completed rows are never rewritten.
- The workstation's toolkit clone is at `6126e97`, not the `527d975` install recorded in CLAUDE.md. CLAUDE.md and README now name both revisions and the stories that used `6126e97`; the install pin was not moved. Toolkit defects found are logged outside this repository.

## Verdict

PASS at level 4 for the build, unit tests, lint and architecture check. Instrumented tests and the release launch smoke passed in CI on API 34 for head f238780, and again for the final reviewed head 063a118, which includes the tests added for the review fixes: Android CI run [51571410343](https://github.com/synchz/focus-garden-android/actions/runs/51571410343) (`build`, `emulator-launch` and `visual-evidence` passed; `:core:data` 96 and `:app` 146 instrumented tests, 2 skipped, 0 failed) and emulator gate run [51571410490](https://github.com/synchz/focus-garden-android/actions/runs/51571410490) (`scope` passed, matrix skipped). PR #18 was squash-merged into `beta` as a47447f. NOT RUN for the emulator gate matrix and device checks.
Approved by: (maintainer)
