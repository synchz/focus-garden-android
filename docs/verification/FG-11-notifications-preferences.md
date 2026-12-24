# FG-11: Completion feedback preferences and local completion notification

Date: 2026-12-24
App commit: branch `feat/fg-11-notifications-preferences` on top of `8a7fd68` (beta). The results below are for the working tree that was then committed as the FG-11 commit.
Toolkit commit: `6126e977a1af71caa24653e8ae47a6ba87b6224d` (the clone the skills were loaded from; CLAUDE.md still records `527d975`, see Known limitations)
Claude Code version: not recorded (the `claude` command was not on the shell path)
Claude model: claude-opus-5-5

## Capability invoked

- Skills (android-agent-toolkit plugin): `android-background-work`, `platform`, `observability-and-instrumentation`, `testing`, `coroutines-patterns`, `debugging-and-error-recovery`.
- Agents: `unit-test-writer` (test design before the tests were written), `android-reviewer` (diff review: changes_requested, findings applied below), `test-engineer` (verification level review).

Highest evidence level reached: 4 (Android build verified) for the build, JVM unit tests and lint. The instrumented tests were compiled only. Nothing reached level 5.

## Design summary

- `:core:domain`: `FocusPreferences` (`hapticsEnabled` on by default, `completionNotificationEnabled` off by default) and `FocusPreferencesRepository` (`StateFlow<FocusPreferences?>`, null until read; writes return `RepositoryResult`). `FakeFocusPreferencesRepository` in the test fixtures.
- `:core:data`: `StoredFocusPreferencesRepository` (internal) on a `BooleanStore` over a private SharedPreferences file (`focus_preferences`, written with `commit` on the IO dispatcher under a mutex, published only after the store confirmed it). It is created through `FocusPreferencesFactory`. Room is untouched: schema stays at version 2, `core/data/schemas` unchanged, so there is no version conflict with other branches.
- `:feature:focus`: a top bar button (tune icon, content description "Completion preferences", 48 dp) opens `FocusPreferencesSheet`, a dialog with two switch rows (one toggleable element each, role Switch, at least 48 dp). It also shows a polite live hint when notifications are chosen but not allowed, with "Open notification settings" (the way out after a permanent denial), and a save error. `FocusPreferencesViewModel` drives it. `CompletionHaptic` plays one `HapticFeedbackType.Confirm` per completion the screen watched, saved with `rememberSaveable`, and reduced motion does not stop it. `FocusRoute` owns the Android 13 permission request: it asks only when turning the notification on, on API 33+, without the permission. The choice is stored whatever the answer.
- `:app` `notification/`:
  - Mechanism (from `android-background-work`): while the user has opted in and a session is running, `CompletionAlarmCoordinator` keeps one inexact `setAndAllowWhileIdle(ELAPSED_REALTIME_WAKEUP)` alarm at the deadline. The deadline comes from `CompletionAlarmPlanner` and uses the same monotonic clock as the session.
  - Rejected alternatives: a coroutine only (the ticker stops about 5 s after the app is left); WorkManager (a new dependency, and its delay is not tied to the session clock); an exact alarm (`SCHEDULE_EXACT_ALARM` permission and a Play policy question, and minute accuracy is not needed); a foreground service (not justified for a nudge).
  - The non-exported `CompletionAlarmReceiver` (`goAsync`, 8 s bound, `@EntryPoint`) calls `completeIfExpired` through `CompletionAlarmHandler`.
  - `CompletionNotifier` posts at most once per completion id (`NotificationLedger`), only when no activity is started, the preference is on and `SystemNotificationGate` allows it. The gate checks the permission, `areNotificationsEnabled` and the channel importance.
  - Every other case is a silent fallback to in-app feedback: denied, never granted, blocked, a throwing gate, or a `SecurityException` while posting.
  - The coordinator also dispatches completions that the screen's ticker records in the same process while the app is hidden. A completion already stored at process start is not notified by the coordinator.
  - The notification is removed when the app becomes visible. Channel `focus_completion` (default importance) is created in `FocusGardenApplication`. `PendingIntent`s are immutable and explicit.
- Observability: one `DiagnosticsLog` facade (logcat tag `FocusGardenNotify`, info level) with `event=... outcome=...` messages and enum values only. No session ids or times are logged; a unit test asserts it. No vendor was added.
- Manifest: `POST_NOTIFICATIONS` and the receiver (`exported="false"`). Still no network permission. Both new SharedPreferences files are covered by the existing `sharedpref` backup and transfer exclusions.

## Files changed

- `:core:domain`: `FocusPreferences.kt` (new), test fixtures `Fakes.kt`, test `FocusPreferencesTest.kt` (new).
- `:core:data`: `FocusPreferencesFactory.kt`, `preferences/BooleanStore.kt`, `preferences/StoredFocusPreferencesRepository.kt` (new). Tests: `preferences/StoredFocusPreferencesRepositoryTest.kt` (new), androidTest `FocusPreferencesStorageTest.kt` (new).
- `:feature:focus`:
  - Main: `FocusScreen.kt`, `FocusTestTags.kt`, `build.gradle.kts` (`activity-compose` from the catalog; test fixtures for tests), `res/values/strings.xml`. New: `FocusPreferencesViewModel.kt`, `FocusPreferencesSheet.kt`, `CompletionHaptic.kt`, `CompletionFeedbackRules.kt`, `NotificationAccess.kt`, `res/drawable/ic_focus_preferences.xml`.
  - Tests (new): `CompletionFeedbackRulesTest.kt`, `FocusPreferencesViewModelTest.kt`.
- `:app`:
  - Main: `AndroidManifest.xml`, `FocusGardenApplication.kt`, `di/DataModule.kt`, `build.gradle.kts` (test dependencies only), `res/values/strings.xml`. New: `di/NotificationModule.kt`, `notification/CompletionNotificationContracts.kt`, `CompletionNotifier.kt`, `CompletionAlarm.kt`, `CompletionAlarmReceiver.kt`, `AndroidNotifications.kt`.
  - Tests: `OfflinePolicyTest.kt`. New: `notification/NotificationFakes.kt`, `CompletionNotifierTest.kt`, `CompletionAlarmTest.kt`.
  - androidTest: `SeededNavigationTest.kt` (supplies the new preferences ViewModel), `FocusPreferencesTest.kt` (new).
- Docs: `CLAUDE.md`, `docs/architecture/001-architecture-decision.md`, `docs/verification/README.md`, this record.

## Verification

Run on the workstation with `JAVA_HOME` set to JDK 17.0.21 (Temurin) and `sdk.dir` (git-ignored `local.properties`) set to an Android SDK with platform 36. Every Gradle run used `--no-daemon`.

| Check | Command | Exit code | Result |
|---|---|---|---|
| Architecture check | `./.github/scripts/check-architecture.sh` | 0 | `Architecture check passed.` |
| Architecture check self test | `bash .github/scripts/test-check-architecture.sh` | 0 | `PASS: all 37 cases met their expectation.` |
| Story verification command | `./gradlew --no-daemon testDebugUnitTest lintDebug :app:compileDebugAndroidTestKotlin` | 0 | `BUILD SUCCESSFUL` (first run, before the review fixes) |
| Same, after the review fixes, plus domain tests and the `:core:data` androidTest compile | `./gradlew --no-daemon :core:domain:test testDebugUnitTest lintDebug :app:compileDebugAndroidTestKotlin :core:data:compileDebugAndroidTestKotlin` | 0 | `BUILD SUCCESSFUL in 4m 10s` |
| Unit test count (JUnit XML reports of the last run) | n/a | n/a | 341 tests, 0 failures, 0 errors, 0 skipped. FG-11 suites: `StoredFocusPreferencesRepositoryTest` 12, `CompletionNotifierTest` 16, `CompletionAlarmTest` 16, `CompletionFeedbackRulesTest` 10, `FocusPreferencesViewModelTest` 6, `OfflinePolicyTest` 7 (2 new), `FocusPreferencesTest` 1 |
| Lint | part of the commands above | 0 | 0 errors in every module. `:app` 18 warnings, all version or SDK notices of the kinds that were already there before (`NewerVersionAvailable`, `GradleDependency`, `AndroidGradlePluginVersion`, `ObsoleteSdkInt`); the one new notice is for the newly referenced `kotlinx-coroutines-test` version. The first run's `ApplySharedPref` and `UseKtx` on the ledger's deliberate `commit` are suppressed with the reason. Feature and data modules: `No issues found.` |
| Merged manifest | `./gradlew --no-daemon -q :app:processDebugMainManifest`, then `grep uses-permission` on `merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml` | 0 | `POST_NOTIFICATIONS` plus the AndroidX signature-level `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` (already there before). No `INTERNET`. Receiver `exported="false"` |
| Mutation check (idempotence) | The ledger guard in `CompletionNotifier` commented out, then `./gradlew --no-daemon :app:testDebugUnitTest -q` | 1 | `39 tests completed, 7 failed`: the repeated alarm, second dispatch, ledger, visible app, SecurityException, concurrent dispatch and later grant cases. File restored afterwards |

Test-driven log: the tests were written after the production code, following the `unit-test-writer` case list. The mutation check above shows that the idempotence tests fail without the ledger guard. One test failed on its first run because of the test itself: `advanceUntilIdle()` does not run work in `backgroundScope`. It now uses `runCurrent()`.

Not run:

- `./gradlew connectedDebugAndroidTest`, including the new `FocusPreferencesTest` (`:app`) and `FocusPreferencesStorageTest` (`:core:data`), and the changed `SeededNavigationTest`. The story forbids local emulators. Both compile. CI (`android-ci.yml`, API 34 emulator) runs them.
- The emulator gate on API 26, 34 and 36. It runs on PRs into `develop` and `main`.
- The real `POST_NOTIFICATIONS` prompt, the denied and "don't ask again" paths, a notification actually posted and shown, the alarm firing under Doze, and a notification tap opening the app. There is no instrumented or gate test for the alarm, receiver, scheduler, ledger or `SystemNotificationGate`.
- A haptic actually felt. The Compose test counts the `onHapticPerformed` callback only.
- The sheet at 200% font. The test sets the font scale around the dialog, but a dialog is its own window and may provide its own density, so 200% inside the sheet is not proven.
- Preferences across a real process death. The storage test uses a second repository in the same process, which may read SharedPreferences' in-memory cache.
- `aat ui-test`, `aat visual-diff` and screenshots: the `aat` CLI is not installed here. Also not run: TalkBack, Switch Access, and any physical device run.

## Merge with beta after FG-07 and FG-08

Merging `origin/beta` (FG-07 #15 and FG-08 #16) into this branch conflicted in `CLAUDE.md`, `docs/verification/README.md` and `SeededNavigationTest`. Both sides were kept: the test factory now builds `FocusPreferencesViewModel` and the FG-08 `GardenViewModel(repository, SavedStateHandle())`. The FG-07 release APK check would have rejected FG-11's `POST_NOTIFICATIONS`, so it was added to `ALLOWED_PERMISSIONS` in `check-release-apk.sh`, and the self test fixture `testdata/release-manifest.xmltree.txt` was replaced with the real `aapt2 dump xmltree` of the merged release APK (it now also holds the non-exported `CompletionAlarmReceiver`).

| Check | Command | Exit code | Result |
|---|---|---|---|
| Architecture check | `./.github/scripts/check-architecture.sh` | 0 | `Architecture check passed.` |
| Architecture check self test | `bash .github/scripts/test-check-architecture.sh` | 0 | `PASS: all 37 cases met their expectation.` |
| Build, unit tests, lint, androidTest compile, release | `./gradlew --no-daemon testDebugUnitTest lintDebug :app:compileDebugAndroidTestKotlin :core:data:compileDebugAndroidTestKotlin :app:assembleRelease` | 0 | `BUILD SUCCESSFUL in 3m 15s` |
| Release APK check | `./.github/scripts/check-release-apk.sh app` | 0 | `check-release-apk: all checks passed` |
| Release APK check self test | `bash .github/scripts/test-check-release-apk.sh` | 0 | `29 passed, 0 failed` |
| Script syntax and workflow YAML | `bash -n .github/scripts/*.sh`, `yaml.safe_load` on `.github/workflows/*.yml` | 0 | No errors |

Not run: instrumented tests, the release launch smoke and the emulator gate (no local emulator; CI runs them).

## Review findings

`android-reviewer` (changes_requested). Each finding and what was done:

- B1 (major): a completion recorded by the screen's ticker in the few seconds after the app was left cancelled the alarm and was never notified. Fixed: the coordinator dispatches completions recorded in the process (`aCompletionRecordedInThisProcessWhileHiddenIsNotified` and two more tests).
- B2: no verification record. This record.
- Ledger I/O ran on `Dispatchers.Default` and a failed commit was ignored. The application scope now runs on IO, and a failed commit is logged.
- One failing `AlarmManager` call would have ended the collection. Now guarded and logged (`aFailingAlarmCallIsLoggedAndTheCoordinatorKeepsFollowing`).
- The sheet hint ignored a blocked channel. `NotificationAccess.allowed` now checks channel importance too.
- Ledger storage in `:app`: recorded as an exception in the decision record.
- No way out after a permanent denial: added "Open notification settings" next to the hint.
- The notification tap could stack a second activity. It now uses the launcher intent.
- `cancel()` created a PendingIntent just to cancel it. It now uses `FLAG_NO_CREATE`.
- Notification icon: checked. `ic_nav_garden` is a single-colour vector.
- Not changed: the binder call in a `remember` initializer (the reviewer rated it acceptable), and a suspend ledger with its own injected dispatcher (the IO application scope covers the threading concern).

`test-engineer`: no claim gets past structural evidence until CI runs the instrumented tests. What was done about its findings:

- `SeededNavigationTest` would have failed at runtime: `FocusRoute` now also needs `FocusPreferencesViewModel`, and that test has no Hilt activity. Fixed by supplying it from the test's factory with a fake repository.
- The "200% font" sheet test was renamed to what it proves (`everythingStaysReachableWithBothNoticesShown`) and documented. The button's content description and click action are now asserted.
- Remaining gaps it listed, all not done:
  - the button inside the FG-04 layout tests at 200% and in landscape;
  - the sheet across rotation;
  - the haptic across recreation;
  - an end-to-end `FocusRoute` permission test;
  - contrast of the dialog text pairs.

`unit-test-writer`: its gaps were addressed in code:

- Preferences that never load would have blocked a dispatch. Now a 3 s timeout, counted as off.
- A gate that throws now counts as not permitted.
- Decision recorded: the choice is stored even when the permission is denied.
- Decision recorded: a not-permitted or failed post marks the completion handled, so a later grant never posts an old one.

## Manual interventions

None. Toolkit defects and friction are logged outside the app repo (`<toolkit-demo>/logs/FG-11/defects.md`).

## Known limitations

- Inexact alarm: under Doze the notification can arrive some minutes after the deadline. The credit never depends on it.
- A force-stop removes the alarm, and so does a reboot (which interrupts the session anyway).
- A completion that arrives before the preferences are read gets no haptic. Preferences are read at start-up, well before any session can end.
- The completion haptic, like the celebration, plays only when the Focus screen watched the session run in this composition.
- Logs at info level stay in release builds. The FG-07 R8 configuration does not strip them (`app/proguard-rules.pro` has no `-assumenosideeffects` rule).
- CLAUDE.md records the toolkit install at `527d975`, while the skills came from the clone at `6126e97`. CLAUDE.md and README now name both revisions and the stories that used `6126e97`; the install pin was not moved.

## Verdict

- PASS: architecture checks, build, unit tests and lint on the workstation.
- NOT RUN: instrumented tests, the emulator gate, and device checks (notification shown, permission prompt, haptic, TalkBack).

Approved by:

## Fix: preferences button touch target (CI run 51457465870)

CI run 51457465870, job `emulator-launch` 159014030609 (API 34, head `231fd76`): `FocusPreferencesTest.theTopBarButtonOpensThePreferences` failed with `Actual height is 40.0.dp, expected at least 48.0.dp`.

Root cause: with the Compose BOM `2025.11.01` (Material 3 1.4), `IconButton` has a 40 dp container. It adds the 48 dp interactive margin with `minimumInteractiveComponentSize()` outside its clickable node, so the clickable, merged semantics node that carries the test tag measured 40 dp. The earlier claim in this record that the button was 48 dp was never measured on a device.

Fix: `Header` in `FocusScreen.kt` gives the `IconButton` `Modifier.size(FocusSpacing.minTouchTarget)` (48 dp). The fixed incoming constraint makes the inner 40 dp container, and the clickable with it, 48 dp. The icon stays 24 dp and centred, and the button has no visible container, so only the ripple bounds grow. The test is unchanged.

| Check | Command | Exit code | Result |
|---|---|---|---|
| Architecture check | `./.github/scripts/check-architecture.sh` | 0 | `Architecture check passed.` |
| Unit tests, lint, androidTest compile, debug APK | `./gradlew --no-daemon testDebugUnitTest lintDebug :app:compileDebugAndroidTestKotlin :app:assembleDebug` | 0 | `BUILD SUCCESSFUL in 1m 33s` |

Not run: `connectedDebugAndroidTest`, including `FocusPreferencesTest`, because local emulators are not allowed. The fixed test runs again in CI on the push.

## Fix: PR #19 review findings B01, B02, B03

On head `23b6a5f` (CI green).

- B01 (High), a notification left over a visible app. Root cause: `CompletionAlarmCoordinator` and `CompletionAlarmHandler` read visibility before calling `CompletionNotifier.dispatch`, so before its mutex and the wait for the preferences. The coordinator's cancel on "app became visible" called `poster.cancel()` outside that mutex. So the cancel could run while a dispatch waited, and the dispatch then posted with its old "hidden" reading. Fix: `CompletionNotifier` reads `AppVisibility` itself, under its mutex: first, again after the preferences and permission checks, and right before the post. If the app came to the front during the post, it removes the notification. The coordinator now cancels through `CompletionNotifier.cancelShown()`, which takes the same mutex, so a cancel waits for a dispatch in progress. `dispatch` no longer takes an `appVisible` argument. `CompletionAlarmHandler` no longer takes `AppVisibility`, and the coordinator no longer takes the poster.
- B02 (High), `StoredFocusPreferencesRepository`: a caller cancelled after `store.write` succeeded made `withContext(ioDispatcher)` throw on return, so the new value was stored but not published. Turned-off notifications stayed on in the process. Fix: once a write starts under the mutex, the write and the publish run in `withContext(NonCancellable)`, so `preferences` always matches what was stored. Waiting for the first read and for the lock can still be cancelled.
- B03 (Medium), durable dedup: the ledger mark was stored after the post, so a crash in between could post the same completion again. Fix: `NotificationLedger.markHandled` returns whether the mark reached storage (`SharedPreferencesNotificationLedger` returns its `commit()` result). `CompletionNotifier` stores the mark before posting. If the mark is not stored or throws, it does not post and returns the new outcome `DispatchOutcome.NOT_RECORDED` (logged as `outcome=not_recorded`). The completion is still shown in the app. Outcomes that do not post are unchanged.

Tests added (JVM):

- `CompletionNotifierTest`:
  - `aCancelThatArrivesWhileThePostWaitsLeavesNoNotificationOverAVisibleApp`: the exact interleaving. The cancel waits for the dispatch, no post, and nothing is left showing.
  - `visibilityIsCheckedAgainAfterThePermissionCheck`
  - `anAppThatBecomesVisibleDuringThePostHasTheNotificationRemoved`
  - `theMarkIsStoredBeforeThePost`
  - `aRestartAfterTheMarkWasStoredDoesNotPostAgain`: the process dies while posting, and a new notifier on the same ledger does not post.
  - `aMarkThatIsNotStoredPostsNothing`
  - `aMarkThatThrowsPostsNothing`
  - `aMarkThatIsNotStoredDoesNotChangeANonPostingOutcome`
- `CompletionAlarmTest.theAppComingToTheFrontWhileADispatchWaitsLeavesNoNotification`: B01 end to end through the coordinator.
- `StoredFocusPreferencesRepositoryTest.cancellationDuringAStoredWriteStillPublishesTheStoredValue`: B02. On the old code it failed with `expected:<false> but was:<true>`, then it passed after the fix.

The existing notifier and alarm tests now set `FakeVisibility` instead of passing `appVisible`. `FakePoster` tracks `showing`, and `FakeLedger` can fail or throw.

| Check | Command | Exit code | Result |
|---|---|---|---|
| B02 test before the fix | `./gradlew --no-daemon -q :core:data:testDebugUnitTest --tests '*StoredFocusPreferencesRepositoryTest'` | non-zero (build failed) | `13 tests completed, 1 failed` (the new test) |
| Mutation check B01 and B03: cancel outside the lock, no visibility rechecks, no fail-closed check | `./gradlew --no-daemon -q :app:testDebugUnitTest --tests '*notification*'` | non-zero (build failed) | `41 tests completed, 6 failed`: the 4 B01 tests and the 2 fail-closed tests. File restored |
| Mutation check B03: mark after the post (the old order) | same | non-zero (build failed) | `41 tests completed, 4 failed`: `theMarkIsStoredBeforeThePost`, `aRestartAfterTheMarkWasStoredDoesNotPostAgain` and the 2 fail-closed tests. File restored |
| Architecture check | `./.github/scripts/check-architecture.sh` | 0 | `Architecture check passed.` |
| Unit tests, lint, androidTest compile, debug APK | `./gradlew --no-daemon testDebugUnitTest lintDebug :app:compileDebugAndroidTestKotlin :app:assembleDebug` | 0 | `BUILD SUCCESSFUL in 51s`. JUnit XML: 294 tests, 0 failures, 0 errors, 0 skipped (`CompletionNotifierTest` 24, `CompletionAlarmTest` 17, `StoredFocusPreferencesRepositoryTest` 13). Lint: `:app` 0 errors, 18 warnings (unchanged); other modules `No issues found.` |

Not run: `connectedDebugAndroidTest` and the emulator gate, because local emulators are not allowed; CI runs them. No real notification, cancel race or process death was observed on a device. The race tests use fakes and test dispatchers only.
