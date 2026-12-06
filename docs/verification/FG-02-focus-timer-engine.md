# FG-02 Focus timer engine: verification record

| Field | Value |
|---|---|
| Date | 2026-12-06 |
| App commit | Pending (set when the change is committed) |
| Toolkit commit | 527d975bc0565fdd946471d99635b95b1227117a |
| Claude Code version | 2.1.332 |
| Claude model | claude-sonnet-5-5 |
| Approved by | Pending |

Note: `docs/verification/README.md` (the evidence template) is not present on this branch, so this record follows the structure of `FG-01-architecture-scaffold.md`.

## Capability invoked

- Skill: none invoked in this change. `android-select-architecture` does not apply because the structure is already decided in `docs/architecture/001-architecture-decision.md`.
- Agent `android-agent-toolkit:android-architect`, invoked read-only twice: once before editing (where the state machine, the one-session rule, completion idempotency and ticking should live) and once on the finished diff. The toolkit has no feature generation capability yet (planned), so the code was written by the main Claude Code session.

## Design

- `:core:domain` (pure Kotlin): `ActiveSession` (id, preset, status, accumulated elapsed millis, last resume clock reading), `CompletedSession`, `FocusRules` (start, pause, resume, elapsed, remaining, isExpired, complete as pure functions that take a clock reading), and an extended `FocusSessionRepository` (pause, resume, cancel, idempotent `completeIfExpired`, `completedSessions` flow).
- `:core:data`: `InMemoryFocusSessionRepository` applies the rules under one lock and reads the clock once per operation. Every mutating call completes an expired session first, so a pause or cancel after the deadline completes it, and cancelling gives no completion before the deadline.
- `:feature:focus`: `FocusUiState` (Idle, Running, Paused, Completed, remaining, progress, enabled actions), `FocusViewModel` (ticker built as a flow under `WhileSubscribed`, remaining recomputed from the injected Clock, injected tick interval through an internal constructor and a public `@Inject` constructor, `onForegrounded`), `TimerRing` (stateless Canvas with an animated sweep and a content description), `FocusScreen`, and an `ON_START` lifecycle effect in `FocusRoute`.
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
- Feature: `FocusUiState`, `FocusViewModel`, `FocusScreen`, `TimerRing` (new), `strings.xml`, `FocusViewModelTest` (rewritten).
- App: `time/ElapsedRealtimeClock` (new), `di/DataModule`.
- Docs: `docs/architecture/001-architecture-decision.md`, this record.

## Verification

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

- Head commit: `1b231047909c617dd48e502059316cdb2fbec70e`
- Conclusion: success, on the first run
- Environment: `ubuntu-latest`, Temurin JDK 17, Gradle 8.13 wrapper

Test counts from the CI run: `FocusRulesTest` 13, `ActiveSessionTest` 3, `FocusPresetTest` 2, `InMemoryFocusSessionRepositoryTest` 18, `FocusViewModelTest` 17, 53 in total, 0 failures.

The app was compiled and the tests were executed only in CI. Nothing was compiled or run locally, and nothing was run on a device or emulator.

## Test coverage written

- `FocusRulesTest` (13): start, pause, resume, remaining from clock readings, clamping, paused time not counted, illegal transitions (pause when paused, resume when running), expiry, completion before and at the deadline, backwards clock reading.
- `ActiveSessionTest` (3).
- `InMemoryFocusSessionRepositoryTest` (18): one session at a time (running and paused), ids, cancel gives no completion, pause and resume, completion exactly once under repeated and concurrent calls (8 threads), pause, cancel and start after the deadline.
- `FocusViewModelTest` (17, live collector on `UnconfinedTestDispatcher`): initial state, start, pause, resume, cancel, tick-driven remaining, no tick-by-tick counting, completion at expiry after advancing virtual time, no duplicate completion, foreground reconcile after a long gap, start after completion, recreation of the screen and of the ViewModel.
- The previous 16 tests were updated where the contract grew (the session type and the ViewModel state).

## Review findings

From the second architect check, details in the evidence files `architect-pre.md` and `architect-post.md`:

- Fixed: the Completed state was never shown because the new session acknowledged its own id (two ViewModel tests would have failed).
- Fixed: `NanoTimeClock` stops in deep sleep on Android, so the app now binds `ElapsedRealtimeClock`.
- Fixed: explicit type arguments on `flatMapLatest` and `flow` to avoid an inference error.
- Not fixed: a recreated ViewModel can show an old completion again (see limitations).
- Listed, not added: concurrent start test, resume after the deadline, `WhileSubscribed` restart test, ticker stops while paused test, TimerRing and instrumented tests.
- Compile risk, now resolved: the `hiltViewModel` import and Hilt with an internal primary and a public `@Inject` secondary constructor were left for CI. They compiled and the tests passed in the CI run.

## Manual interventions

- None. CI passed on the first run, so no fixes were needed after it.

## Known limitations

- In-memory only: sessions and completions are lost when the process ends (Room is PR 03).
- No notification, alarm or foreground service. Completion is reconciled when the app returns to the foreground or reopens, so a session that ends in the background shows as complete only then.
- The completed message can reappear after the ViewModel is recreated while the process is alive.
- The first frame after recreation can show Idle before the first real state.
- No device run, no Compose or instrumented tests.
- `MINUTES_1` remains a production preset.

## Verdict per acceptance criterion

| Criterion | Verdict |
|---|---|
| Start, pause, resume and cancel operate correctly | PASS in CI (unit tests, 53 passed) |
| Only one session can run at a time | PASS in CI (repository and ViewModel tests) |
| Completion happens once, duplicate events create no duplicate | PASS in CI (repository tests including concurrent calls, and ViewModel tests) |
| Rotation preserves session state | Covered by ViewModel and repository tests only (recreation of the screen and of the ViewModel, passed in CI). NOT RUN on a device. |
| Fake-clock tests cover every state transition | PASS in CI (`FocusRulesTest` and the repository and ViewModel tests, all with fake clocks) |
| Module rules unchanged | PASS by reading (no build file changed, no new project dependency) |
