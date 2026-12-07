# FG-02 Focus timer engine: verification record

| Field | Value |
|---|---|
| Date | 2026-12-06 |
| App commit | Fix round: `5ece108`, merged with the scaffold branch in `3214b1d` (CI run 47766748670, success). Earlier verified commit: `1b23104` (CI run 47674951887) |
| Toolkit commit | 527d975bc0565fdd946471d99635b95b1227117a |
| Claude Code version | 2.1.332 |
| Claude model | claude-sonnet-5-5 |
| Approved by | Pending |

Note: `docs/verification/README.md` (the evidence template) is not present on this branch, so this record follows the structure of `FG-01-architecture-scaffold.md`.

## Capability invoked

- Skill: none invoked in this change. `android-select-architecture` does not apply because the structure is already decided in `docs/architecture/001-architecture-decision.md`.
- Agent `android-agent-toolkit:android-architect`, invoked read-only twice: once before editing (where the state machine, the one-session rule, completion idempotency and ticking should live) and once on the finished diff. The toolkit has no feature generation capability yet (planned), so the code was written by the main Claude Code session.

## Fix round after the first CI run

The first version (`1b23104`) passed CI. Four blocking problems and several smaller ones were found in it afterwards. This round fixes them (commit `5ece108`, merged in `3214b1d`). The changes were compiled and tested only in CI (run 47766748670, success, see Verification). Nothing was compiled or run locally.

| Id | Problem | Fix |
|---|---|---|
| B01 | Cancel acted at once | Cancel opens a confirmation dialog (`pendingCancelSessionId` in `FocusUiState`, held in the ViewModel). The dialog closes when its session is no longer active. Confirming after expiry keeps the completion |
| B02 | An old completion could reappear after the ViewModel was recreated | Acknowledgement moved into the repository (`FocusRepositoryState.lastAcknowledgedCompletionId`, `acknowledgeCompletion`). Start, applied cancel, preset selection and a Done button acknowledge |
| B03 | Pause, resume and cancel could hit a later session | The repository calls take `expectedSessionId`, checked inside the same lock, and return a `SessionMutationResult`. The screen passes the id it showed |
| B04 | Lifecycle tests did not stop the collectors | New tests cancel every collector, pass the 5 second timeout and check that the clock is no longer read |
| B05 | Controls could be unreachable after rotation | The screen scrolls, has a landscape arrangement and an adaptive ring size, and every element has a test tag (`FocusTestTags`) |
| N01 | Preset after completion | Selecting a preset acknowledges the completion and shows Idle with that length |
| N02 | Snapshot | One immutable `FocusRepositoryState` flow, replaced once per transition. `activeSession` and `completedSessions` are derived from it |
| N03 | Pause or resume at the deadline | `FocusRules.pause` and `resume` return null at or after the deadline (documented precondition) |
| N04, N05 | Concurrency tests | Added, with bounded waits and executor shutdown in `finally` |
| N06 | Foreground refresh | `onForegrounded` also restarts the clock reading, so the display updates without waiting for a tick |
| N07 | Records | This file and the ADR |

All non-blocking items were done. Nothing was skipped.

## Design

- `:core:domain` (pure Kotlin): `ActiveSession` (id, preset, status, accumulated elapsed millis, last resume clock reading), `CompletedSession`, `FocusRules` (start, pause, resume, elapsed, remaining, isExpired, complete as pure functions that take a clock reading), `FocusRepositoryState` (active session, completions, acknowledgement mark) and `SessionMutationResult`, and an extended `FocusSessionRepository` (a `state` flow, session-scoped pause, resume and cancel, `acknowledgeCompletion`, idempotent `completeIfExpired`).
- `:core:data`: `InMemoryFocusSessionRepository` applies the rules under one lock, reads the clock once per operation and publishes one snapshot per transition. Every mutating call completes an expired session first, so a pause or cancel after the deadline completes it, and cancelling gives no completion before the deadline.
- `:feature:focus`: `FocusUiState` (Idle, Running, Paused, Completed, remaining, progress, enabled actions), `FocusViewModel` (ticker built as a flow under `WhileSubscribed`, remaining recomputed from the injected Clock, injected tick interval through an internal constructor and a public `@Inject` constructor, `onForegrounded`), `TimerRing` (stateless Canvas with an animated sweep and a content description), `FocusScreen` (scrollable, portrait and landscape arrangements, cancel confirmation dialog), `FocusTestTags`, and an `ON_START` lifecycle effect in `FocusRoute`.
- `:app`: `ElapsedRealtimeClock` (`SystemClock.elapsedRealtime()`) bound in `DataModule`.
- Module rules are unchanged. No `:core:designsystem`.

## Deviations from the plan

- `FocusSession` was replaced by `ActiveSession` (architect advice: two active-session types would drift). `FocusSessionTest` became `ActiveSessionTest`.
- `FocusRules.cancel` is not a function: cancelling only clears the active slot, in the repository.
- The test for the plan's `FocusRules` illegal transitions returns null instead of throwing.
- The ADR was updated (rules live in `FocusRules`, screen drives the timer, clock implementation).
- The CLAUDE.md module section update is deferred because CLAUDE.md is added by another PR (PR 00).

## Files changed

- Domain: `ActiveSession`, `CompletedSession`, `FocusRules`, `FocusSessionRepository` (changed), `FocusSession` (removed). Tests: `FocusRulesTest`, `ActiveSessionTest`, `FocusSessionTest` (removed).
- Data: `InMemoryFocusSessionRepository` (changed), `InMemoryFocusSessionRepositoryTest` (rewritten).
- Feature: `FocusUiState`, `FocusViewModel`, `FocusScreen`, `TimerRing` (new), `FocusTestTags` (new, fix round), `strings.xml`, `FocusViewModelTest` (rewritten).
- Fix round: also `FocusRepositoryState` (new), `SessionMutationResult` (in `FocusSessionRepository.kt`), `FocusRules`, and the three test files for domain rules, repository and ViewModel.
- App: `time/ElapsedRealtimeClock` (new), `di/DataModule`.
- Docs: `docs/architecture/001-architecture-decision.md`, this record.

## Verification

### Fix round: commit `3214b1d` (CI run 47766748670)

CI run: workflow Android CI, event `pull_request`, head commit `3214b1d` (merges `feature/fg-01-architecture-scaffold` at `55aa623` into the fix commit `5ece108`). Conclusion: success.

| Check | Where | Result |
|---|---|---|
| Architecture boundary check | job `build` (146453572922) | PASS in CI |
| Unit tests (`:core:domain`, `:core:data`, `:feature:focus`) | job `build` | PASS in CI: 100 of 100 passed, 0 failures, 0 errors, 0 skipped |
| Lint (`lintDebug`) | job `build` | PASS in CI |
| Build (`assembleDebug`) | job `build` | PASS in CI. APK SHA-256 `e23817247a9ec5fc911dd5ea6b264c1e9af1fa9631eac40ec4f2a8a1f9000f40` |
| Emulator launch (`launch-smoke.sh`) | job `emulator-launch` (146453573354) | PASS in CI: `am start -W` reported `Status: ok`, the process was running (pid 3132), no `FATAL EXCEPTION` for the package |
| Instrumented tests (`connectedDebugAndroidTest`) | job `emulator-launch` | PASS in CI: 3 of 3 passed |
| Physical device | none | NOT RUN, no physical device |
| Local Gradle | any | Not run, reason: shared machine, builds happen in CI |

Emulator: API 34 `google_apis` x86_64 (Android 14, `emulator-5554`), `pixel_6` profile. The APK installed in this job has SHA-256 `b3dabddab05d590690fc4c647fc640edc6a307aad3cdf2a20c6ecb67a8c21fd9`. It differs from the `build` job APK because the job built the same commit separately.

Instrumented test results:

| Test | Result | Time |
|---|---|---|
| `LaunchSmokeTest.focusScreenStartsAndCancelsASession` | PASS | 2.9 s |
| `CancelConfirmationTest.dismissingKeepsTheSessionAndConfirmingEndsIt` | PASS | 5.1 s |
| `RotationTest.sessionAndControlsSurviveRotationAndRecreation` | PASS | 9.7 s |

The `RotationTest` logcat shows the device configuration changing to landscape (w866dp h363dp, `land`) and back to portrait (w411dp h842dp, `port`) during the test, so the landscape layout was exercised on the emulator.

Still not covered: process death (storage is in memory until Room in FG-03), a physical device check (NOT RUN), and font scale and visual polish (FG-04).

### Earlier verified commit `1b23104` (CI run 47674951887)

Results below are for the earlier commit and are kept as history. They do not cover the fix round.

| Check | Command | Result |
|---|---|---|
| Module list | `./gradlew projects` | PASS in CI (exit 0) |
| Domain classpath | `./gradlew :core:domain:dependencies --configuration compileClasspath` | PASS in CI (exit 0) |
| Unit tests | `./gradlew :core:domain:test :core:data:test testDebugUnitTest` | PASS in CI (exit 0): 53 tests, 0 failures |
| Lint | `./gradlew lintDebug` | PASS in CI (exit 0) |
| Build | `./gradlew :app:assembleDebug` | PASS in CI (exit 0) |
| APK checksum and artifact | `sha256sum app-debug.apk` | PASS in CI: artifact `focus-garden-debug-apk` (`app-debug.apk` and `.sha256`), SHA-256 `459807d8a0aa616fccac5f428ebca585dc106ea8836a70556816045c355b0986`, retention 14 days |
| Local Gradle | any | Not run, reason: shared machine, builds happen in CI |
| Device or emulator launch | `installDebug` | NOT RUN, no device |

CI run: https://github.com/synchz/focus-garden-android/actions/runs/47674951887

- Head commit (earlier verified commit): `1b231047909c617dd48e502059316cdb2fbec70e`
- Conclusion: success, on the first run
- Environment: `ubuntu-latest`, Temurin JDK 17, Gradle 8.13 wrapper

Test counts from the CI run: `FocusRulesTest` 13, `ActiveSessionTest` 3, `FocusPresetTest` 2, `InMemoryFocusSessionRepositoryTest` 18, `FocusViewModelTest` 17, 53 in total, 0 failures.

For `1b23104` the app was compiled and the tests were executed only in CI, and nothing was run on a device or emulator. For the fix round, the emulator results are in the section above. Nothing was compiled or run locally in either round, and nothing was run on a physical device.

## Test coverage written

Coverage of the earlier verified commit (counts from CI run 47674951887):

- `FocusRulesTest` (13), `ActiveSessionTest` (3), `InMemoryFocusSessionRepositoryTest` (18), `FocusViewModelTest` (17).

Tests added or rewritten in the fix round (the unit tests passed in CI run 47766748670, 100 of 100 across all modules; the per-class counts were not recorded, so none are claimed here):

- `FocusRulesTest` (N03): `pauseJustBeforeTheDeadlineIsAllowed`, `pauseAtTheDeadlineIsRefusedSoTheSessionCanBeCompleted`, `pauseAfterTheDeadlineIsRefused`, `resumeOfAPausedSessionWithTimeLeftIsAllowedAtAnyLaterReading`, `resumeOfAPausedSessionWithNoTimeLeftIsRefused`, `resumeAtTheDeadlineOfARunningSessionIsRefused`.
- `InMemoryFocusSessionRepositoryTest` was rewritten for the new contract. New tests by finding:
  - B03: `aStalePauseCannotPauseTheNextSession`, `aStaleResumeCannotResumeTheNextSession`, `aStaleCancelCannotCancelTheNextSession`, `anIdThatNeverExistedChangesNothing`, `aStaleCancelOfACancelledSessionCannotCancelTheNextOne`, plus result values for cancel, pause and resume.
  - B02 (repository side): `aNewCompletionIsUnacknowledged`, `acknowledgingACompletionClearsItAndIsRepeatable`, `acknowledgingAnUnknownOrActiveIdChangesNothing`, `startingASessionAcknowledgesEarlierCompletions`, `cancellingAcknowledgesEarlierCompletionsAndAddsNone`, `cancelAfterExpiryLeavesTheNewCompletionUnacknowledged`.
  - N02: `noCollectorSeesTheSessionClearedWithoutItsCompletion`, `noCollectorSeesTheOldSessionClearedBeforeTheNewOneStarts`.
  - N03, N04: `pauseAtTheDeadlineCompletesInsteadOfPausing`, `resumeAtTheDeadlineOfARunningSessionCompletesIt`, `resumeAfterTheDeadlineOfARunningSessionCompletesItOnce`, `resumeAfterALongPauseStartsCountingFromTheResume`, `multiplePauseAndResumeCyclesCountOnlyRunningTime`, `simultaneousStartsCreateExactlyOneSession`, `startRacingCompletionRecordsTheOldSessionOnceAndStartsOneNew`, `pauseRacingCompletionNeverPausesAnExpiredSession`, `cancelRacingCompletionKeepsTheCompletion`, and the earlier concurrent completion test. The concurrency tests use bounded waits (5 seconds) and shut the executor down in `finally`.
- `FocusViewModelTest` was rewritten (fake repository follows the new contract). New tests by finding:
  - B01: `tappingCancelOpensTheConfirmationAndChangesNothingElse`, `dismissingTheConfirmationKeepsTheSession`, `confirmingTheCancelClearsTheSessionWithNoCompletionRecord`, `confirmingAfterTheSessionExpiredKeepsExactlyOneCompletionAndNoCancellation`, `theConfirmationClosesWhenTheSessionExpiresWhileItIsOpen`, `theConfirmationSurvivesANewCollectorOnTheSameViewModel`, `anOldConfirmationCannotCancelALaterSession`.
  - B02: `aRecreatedViewModelDoesNotReplayACompletionThatWasAlreadySuperseded` (complete A, start B, cancel B, Idle, new ViewModel on the same repository is Idle), `aRecreatedViewModelStillShowsACompletionThatWasNotAcknowledged`, `cancellingTheNextSessionDoesNotShowTheOldCompletionAgain`.
  - B03: `aStalePauseForTheFirstSessionDoesNotPauseTheSecond`, `aStaleResumeForTheFirstSessionDoesNotResumeTheSecond`, `aStaleCancelForTheFirstSessionDoesNotCancelTheSecond`.
  - B04: `aRunningSessionIsCorrectAfterAllCollectorsStoppedBeyondTheTimeout`, `anExpiredSessionIsCompletedOnceAfterResubscribingAndForegrounding`, `aPausedSessionAccumulatesNoTimeWhileCollectorsAreStopped`, `foregroundingAfterALongGapWithNoCollectorsCompletesTheSession` (replaces the earlier test of a similar name), `aRecreatedViewModelOnTheSameRepositoryShowsTheRunningSession`, `aNewCollectorOnTheSameViewModelSeesTheRunningSession` (the earlier "survives the screen being recreated" test, renamed because it only adds a collector).
  - N01: `selectingAPresetAfterCompletionAcknowledgesItAndShowsTheSelectedDuration`, `dismissingTheCompletionReturnsToIdle`.
  - N06: `foregroundingRefreshesTheRemainingTimeWithoutWaitingForATick`.

How the lifecycle tests work, and what they do not show:

- "Recreation" is a ViewModel cleared through `ViewModelStore.clear()` and a new ViewModel created over the same repository instance. It models a screen that is closed and reopened while the process lives. It is not a real configuration change, and no Activity is involved.
- "Collectors stopped" means every collector job is cancelled and virtual time moves beyond the 5 second `WhileSubscribed` timeout, so the upstream flow and the ticker are cancelled. The tests check that the fake clock read count does not grow afterwards, then advance the fake clock and resubscribe.
- Process death is not covered, because storage is in memory. A killed process loses the session.
- Not covered by unit tests: the Compose screen, the dialog and rotation on a device. These are covered by the instrumented tests described in the next section.

## Merge of the scaffold branch and instrumented tests

The FG-01 scaffold branch is merged into this branch. It brings the emulator CI job, `LaunchSmokeTest`, the androidTest dependencies, the architecture check script and pinned actions. The instrumented tests now run in CI on this branch.

Conflicts and how they were resolved:

- `FocusScreen.kt`: this branch's layout, controls and cancel dialog are kept. The scaffold's test tags are kept too, with a single `FocusTestTags` object in `FocusTestTags.kt` (the copy the scaffold added inside `FocusScreen.kt` is removed). `TITLE` and `SESSION_STATUS` were added to it. The title tag is applied in the shared header and the status text (new string "Session running", or "Paused") in both the portrait and the landscape arrangement. The scaffold's static "session started" text and its single-callback cancel button are replaced by this branch's session-scoped controls.
- `FocusViewModelTest.kt`: this branch's fake repository, fake clock and helpers are kept. The scaffold's cleanup is kept in a form that fits them: every `ViewModelStore` a test creates is recorded and cleared in `tearDown`.
- Callers of `pauseSession`, `resumeSession`, `cancelActiveSession` and `FocusScreen` were checked by search. `:app` only calls `FocusRoute()`, so it needs no change.

Instrumented tests (`app/src/androidTest`, real application and Hilt graph, `createAndroidComposeRule<MainActivity>()`). Each ends in Idle because the repository is an in-memory singleton:

- `LaunchSmokeTest`: updated so that after tapping cancel it taps the dialog confirm action, then expects idle.
- `CancelConfirmationTest`: start, cancel, keep going (still running), cancel, discard (idle).
- `RotationTest`: start, rotate to landscape, check the running status and that pause and cancel can be scrolled to and are displayed, pause, check resume is reachable, rotate back to portrait and check the paused state, resume, `recreate()` the activity and check the session survives, then cancel and confirm. The orientation request is reset to unspecified afterwards.

Results: all three passed on the API 34 emulator in CI run 47766748670 (job `emulator-launch`), see Verification. Nothing was built or run locally for this merge.

## Review findings

From the second architect check, details in the evidence files `architect-pre.md` and `architect-post.md`:

- Fixed: the Completed state was never shown because the new session acknowledged its own id (two ViewModel tests would have failed).
- Fixed: `NanoTimeClock` stops in deep sleep on Android, so the app now binds `ElapsedRealtimeClock`.
- Fixed: explicit type arguments on `flatMapLatest` and `flow` to avoid an inference error.
- Was open after the first round, fixed in the fix round: a recreated ViewModel could show an old completion again.
- Was listed after the first round, added in the fix round: concurrent start test, resume after the deadline, `WhileSubscribed` restart test. Instrumented tests were added with the scaffold merge (see above). Still not added: a dedicated `TimerRing` test.
- Compile risk, now resolved: the `hiltViewModel` import and Hilt with an internal primary and a public `@Inject` secondary constructor were left for CI. They compiled and the tests passed in the CI run.

## Manual interventions

- None for the first version (`1b23104`): CI passed on its first run.
- None recorded for the fix round: the CI run for `3214b1d` passed and no change was made after it.

## Known limitations

- In-memory only: sessions and completions are lost when the process ends (Room is PR 03).
- No notification, alarm or foreground service. Completion is reconciled when the app returns to the foreground or reopens, so a session that ends in the background shows as complete only then.
- The first frame after recreation can show Idle before the first real state.
- The instrumented tests passed on an API 34 emulator in CI. There was no check on a physical device (NOT RUN), and the cancel dialog and the landscape layout have not been seen on a screen by hand. Font scale and visual polish are left to FG-04.
- The cancel dialog state and the selected length live in the ViewModel, so they survive rotation but not process death.
- `MINUTES_1` remains a production preset.

## Verdict per acceptance criterion

Evidence for the fix round is CI run 47766748670 (head `3214b1d`): 100 of 100 unit tests, lint, build, and 3 of 3 instrumented tests on an API 34 emulator.

| Criterion | Verdict |
|---|---|
| Start, pause, resume and cancel operate correctly | PASS in CI for `1b23104` (53 tests) and for `3214b1d` (unit tests, 100 of 100 passed). The start and cancel path also ran on an emulator (`LaunchSmokeTest`) |
| Only one session can run at a time | PASS in CI for `1b23104` and for `3214b1d` (repository and ViewModel tests, including the concurrent start test) |
| Completion happens once, duplicate events create no duplicate | PASS in CI for `1b23104` and for `3214b1d` (repository tests including concurrent calls, and ViewModel tests) |
| Cancellation asks for confirmation (B01) | PASS in CI: ViewModel tests, and `CancelConfirmationTest` on the emulator (dismissing keeps the session, confirming ends it). `LaunchSmokeTest` also confirms through the dialog |
| Pause, resume and cancel are scoped to a session id (B03) | PASS in CI by unit tests (repository and ViewModel stale-id tests). Not exercised by an instrumented test |
| Completion is shown once and not again after recreation (B02) | PASS in CI by unit tests: a ViewModel recreated over the same repository, with the acknowledgement held in the repository. The emulator `recreate()` step in `RotationTest` checks a running session, not a completion, so the completed screen after a real recreation was not run on a device. Process death is not covered |
| Rotation and lifecycle preserve session state | PASS in CI: `RotationTest` on the emulator (landscape, back to portrait, `recreate()`, session and paused state kept), plus the lifecycle and collector-stop unit tests. Process death is not covered. NOT RUN on a physical device |
| Controls are reachable after rotation (B05) | PASS in CI on an API 34 emulator: `RotationTest` scrolled to pause and cancel in landscape (the logcat shows the switch to landscape and back) and found resume after pausing. Other screen sizes, font scale and a physical device were not checked |
| Fake-clock tests cover the state transitions listed in the test sections (start, pause, resume, cancel, expiry completion, start after expiry, stale-id mutations, acknowledgement, collector stop and resubscribe) | PASS in CI for `3214b1d` (unit tests, 100 of 100). Not every combination is tested: for example pause or resume while the clock goes backwards at repository level, and a dedicated `TimerRing` test, are not written |
| Module rules unchanged | PASS by reading (no build file changed, no new project dependency) for `1b23104`. For `3214b1d` the architecture boundary check passed in CI |

Overall verdict for the fix round: PASS in CI and on an emulator. The blocking problems B01 to B05 listed above all have passing CI evidence. Open items: process death (Room in FG-03), a physical device check (NOT RUN), and font scale and visual polish (FG-04). "Approved by" is unchanged (Pending).
