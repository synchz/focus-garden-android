# FG-03: Room persistence and process death recovery

Date: 2026-12-07
App commit: CI results below are for `50b0019` (run 5), `ecb11f1` (run 4), `4ecec68` (run 3), `d518504` (run 2) and `fad83c2` (run 1) on `feature/fg-03-room-persistence`, created from `beta`. The commit that adds the records and the README, CLAUDE.md and architecture decision updates changes documentation only. Its CI result is recorded by the maintainer outside this file, so none is claimed for it here
Toolkit commit: 527d975bc0565fdd946471d99635b95b1227117a
Claude Code version: 2.1.332
Claude model: claude-sonnet-5-5

## Capability invoked

- Skill: none invoked. The structure was decided in `docs/architecture/001-architecture-decision.md`, which this change updates.
- Agent: `android-agent-toolkit:android-architect`, invoked twice, read-only: before editing (where Room lives, atomicity over transactions, restore timing) and on the finished working tree.
- Toolkit gap: a Room persistence capability is planned in the toolkit and is not available at this pin, so the main Claude Code session wrote the Room code (gap id FG-GAP-06). Project inspection (`aat inspect`) is also not available at this pin (FG-GAP-04), so no static project discovery ran.

Highest evidence level reached: build, JVM tests and emulator tests ran in CI (see Verification). No physical device run and no real reboot test.

## Design summary

- `:core:data` is now an Android library (namespace `org.synchz.focusgarden.core.data`) with Room 2.8.5 and KSP. Room types are `internal` and Room is an `implementation` dependency. `RoomFocusRepository` is `internal`, and `:app` obtains a `FocusSessionRepository` through `FocusRepositoryFactory`, binds it as a singleton, and supplies the Android clocks, boot identity and zone provider.
- `RoomFocusRepository` runs every operation under one mutex and in one Room transaction, and publishes one snapshot after the commit. Completions have the session id as primary key and are inserted with IGNORE. Session ids and the acknowledgement mark are stored in a one-row meta table.
- After process death a session is restored by the pure function `RestoreTiming` in `:core:domain`. The monotonic delta counts only within a confirmed same boot (stored and current `Settings.Global.BOOT_COUNT` both known and equal, and the current reading not lower). After a reboot, or when the boot cannot be confirmed, the session is interrupted with no credit and no completion record, and a one time notice is shown. The wall clock never adds focus time. A paused session gains nothing while the process was dead.
- `:feature:focus` changed in two ways. Round 1: test tag semantics (`testTagsAsResourceId`) on the cancel confirmation dialog surface, so uiautomator can see the dialog tags. Round 2: a Loading state, an Error state with Retry, operation error text, and the interruption notice with a Dismiss button (`FocusScreen`, `FocusUiState`, `FocusViewModel`, `FocusTestTags`, strings). No new dependency. Feature dependencies are unchanged and it still does not import Room or `:core:data`.

## Files changed

- Build: `gradle/libs.versions.toml` (Room 2.8.5, room plugin, androidx test core), `build.gradle.kts`, `core/data/build.gradle.kts`.
- Domain: `WallClock`, `BootIdentity`, `RestoreTiming` (new). Test: `RestoreTimingTest`.
- Data: `RoomFocusRepository`, `room/FocusDatabase`, `room/FocusDao`, `room/ActiveSessionEntity`, `room/CompletedSessionEntity`, `room/RepositoryMetaEntity`. Instrumented tests in `core/data/src/androidTest`: `FocusDaoTest`, `RoomFocusRepositoryTest`, `ProcessRestartTest`, `MigrationTest`, `TestFixtures`. `InMemoryFocusSessionRepository` and its unit tests are kept.
- App: `di/DataModule` (changed), `time/SystemWallClock`, `time/SettingsBootIdentity` (new), `MainActivity` (test tags as resource ids).
- CI and scripts: `.github/workflows/android-ci.yml`, `.github/scripts/check-architecture.sh` (Room rules), `.github/scripts/process-death-smoke.sh` (new; fixed after run 1, see run history).
- Docs: `docs/architecture/001-architecture-decision.md`, this record. Round 1 did not change `README.md` and `CLAUDE.md`. They were updated in the records commit after round 2, because after merging `beta` they described the earlier in-memory state.
- `:feature:focus`: the dialog surface change (round 1) and the Loading, Error and interruption UI (round 2), described above.
- Schema: `core/data/schemas/org.synchz.focusgarden.core.data.room.FocusDatabase/1.json` (3 tables), copied unchanged from the output of CI run 47775578961. `2.json` (version 2) was copied unchanged from the build output of CI run 47786364746 (see run 4).
- CI: the step "Check exported Room schema is committed" now fails the build (`::error::` and `exit 1`) when the schema is missing or changed.

## Verification

Local Gradle: not run. Reason: this machine is shared and builds are not allowed in this window. Builds and tests ran in GitHub Actions.

### CI run history

| Run | Commit | Result | Notes |
|---|---|---|---|
| 1: 47774481789 | `fad83c2` | Failure | Job `build`: success. Job `emulator-launch`: failure in `process-death-smoke.sh` step 5. uiautomator could not see the confirm tag because the dialog is a separate window. Also `am kill` did not end the process, so the script fell back to force-stop. |
| 2: 47775578961 | `d518504` | Success | Fix for run 1: `testTagsAsResourceId` on the dialog surface, and the process is killed with `run-as kill -9` while the app is in the background. Details below. |
| 3: 47776772109 | `4ecec68` | Success | Committed Room schema and the strict schema step. Both jobs passed, including the schema check, which ran for the first time. Details below. |
| 4: 47786364746 | `ecb11f1` | Failure | Round 2 code. Build compiled, JVM unit tests passed, architecture check self test and check passed, then the strict schema step failed because `2.json` was not yet committed. Emulator job: 2 test failures, both wrong test expectations. Details below. |
| 5: 47787600479 | `50b0019` | Success | `2.json` committed, two test expectations corrected, no production code change. Details below. |

### Run 5 results

Run 47787600479 at `50b0019`, conclusion success.

Job `build` (id 146521593316). Build job APK sha256: `9d0292a00bf556a2b9769404eacb09c7ce5740f623ed45f8c20c532a84445354`.

Job `emulator-launch` (id 146521592779), API 34 `google_apis` x86_64 emulator. Emulator job APK sha256: `210beb0db588a59b05d733be664a6eac2a1974eaf970a5f0ce3fe0bec7d3cd20`. The two APK checksums differ because the two jobs build separately.

| Check | Command | Result |
|---|---|---|
| Architecture check self test (CI, job `build`) | `.github/scripts/test-check-architecture.sh` | Passed: "PASS: all 14 cases met their expectation." |
| Architecture boundaries (CI, job `build`) | `.github/scripts/check-architecture.sh` | Passed: "Architecture check passed." |
| JVM unit tests (CI, job `build`) | `./gradlew :core:domain:test testDebugUnitTest` | Passed: 150 of 150 (FocusViewModelTest 46, InMemoryFocusSessionRepositoryTest 42, InMemoryContractTest 23, FocusRulesTest 21, RestoreTimingTest 13, ActiveSessionTest 3, FocusPresetTest 2) |
| Room schema export committed (CI, job `build`) | CI step "Check exported Room schema is committed" | Passed: "Exported Room schema matches the committed files." |
| Lint (CI, job `build`) | `./gradlew lintDebug` | Passed |
| Debug build (CI, job `build`) | `./gradlew :app:assembleDebug` | Passed |
| Launch smoke (CI, job `emulator-launch`) | `.github/scripts/launch-smoke.sh` | Passed |
| Process death smoke, strict scenario (CI, job `emulator-launch`) | `.github/scripts/process-death-smoke.sh launch-evidence/process-death` | Passed. Process ended by `run-as kill -9` (SIGKILL while in the background). Remaining time 24:56 before the kill and 24:47 after restore, running text shown, no Start control |
| Process death smoke, force-stop scenario (CI, job `emulator-launch`) | `SCENARIO=force-stop .github/scripts/process-death-smoke.sh launch-evidence/process-death-force-stop` | Passed. Process ended by `am force-stop`. Remaining time 24:56 then 24:47 |
| Instrumented tests (CI, job `emulator-launch`) | `./gradlew --continue :app:connectedDebugAndroidTest :core:data:connectedDebugAndroidTest` | Passed: 86 of 86. `:app` 3 (LaunchSmokeTest, CancelConfirmationTest, RotationTest). `:core:data` 83 (RoomContractTest 23, ProcessRestartTest 20, RoomFocusRepositoryTest 13, FocusDaoTest 10, RoomFailureAndCancellationTest 9, MigrationTest 4, UnreadableRowsTest 4) |
| Physical device | none | Not run. No physical device |
| Real reboot | none | Not run. A real reboot cannot be driven from CI. The reboot policy is covered by `RestoreTimingTest` (JVM) and `ProcessRestartTest` (simulated restart with changed boot ids) |

### Run 4 results and fixes

Run 47786364746 at `ecb11f1`, conclusion failure.

- Job `build`: compiled, JVM unit tests passed, the architecture check self test and check passed. The strict schema step then failed because `core/data/schemas/.../2.json` was generated by the build but not yet committed. This is the first time the schema gate's failing path was exercised for real. It failed for the intended reason.
- Job `emulator-launch`: launch smoke passed, both process death scenarios passed, `:app` instrumented tests passed 3 of 3. `:core:data` ran 83 tests with 2 failures:
  - `ProcessRestartTest.completedHistoryIsUnchangedByARebootThatInterruptsASession`: the test expected the wrong acknowledgement id. Starting a session acknowledges the latest completion, so the stored value was the id of the second completion, as documented. The history, the cleared session and the notice were correct.
  - `RoomFailureAndCancellationTest.anOperationAfterAFailedLoadReturnsFailedAndDoesNotThrow`: the test read the failing DAO directly while reads were set to fail, so the exception came from the test body. The repository returned `Failed` as intended.
- Fix in `50b0019`: `2.json` was copied unchanged from the build output of run 4, and the two test expectations were corrected. No production code changed.

### Run 3 results

Run 47776772109 at `4ecec68`, conclusion success.

Job `build` (id 146485804221). Build job APK sha256: `88ee944f881c25a37395ca130de3d290fccd0681da48290236e35d35f2aa9404`.

Job `emulator-launch` (id 146485803746). Emulator job APK sha256: `b28f27871c2441ad5e685e1decf1d8a5b70f15975f405f73f512eb0439ee8f0c`. The two APK checksums differ because the two jobs build separately.

| Check | Command | Result |
|---|---|---|
| Room schema export committed (CI, job `build`) | CI step "Check exported Room schema is committed" (strict mode, fails on a missing or changed schema) | Passed. The step printed "Exported Room schema matches the committed files." |
| JVM unit tests (CI, job `build`) | `./gradlew :core:domain:test testDebugUnitTest` | Passed: 109 of 109 |
| Lint (CI, job `build`) | `./gradlew lintDebug` | Passed |
| Debug build (CI, job `build`) | `./gradlew :app:assembleDebug` | Passed |
| Launch smoke (CI, job `emulator-launch`) | `.github/scripts/launch-smoke.sh` | Passed |
| Process death smoke (CI, job `emulator-launch`) | `.github/scripts/process-death-smoke.sh launch-evidence/process-death` | Passed. The script printed "Process death smoke check passed." |
| Instrumented tests (CI, job `emulator-launch`) | `./gradlew --continue :app:connectedDebugAndroidTest` and `./gradlew --continue :core:data:connectedDebugAndroidTest` | Passed: 42 of 42 (39 in `:core:data`, 3 in `:app`) |

The commit that adds this run 3 section to the record changes documentation only.

### Run 2 results

Job `build` (id 146481942409). Build job APK sha256: `228827d7dbfb6c252762e8265647e7c620f1d9c84e9fc82da9fb2324d371ae46`.

Job `emulator-launch` (id 146481942085): API 34 `google_apis` x86_64 emulator (Android 14). Emulator job APK sha256: `168b6c10037d6af252a6ae67f7bf77a185ec04f1c320c3726c49502d5b1e3a29`. The two APK checksums differ because the two jobs build separately. Artifact `focus-garden-emulator-launch` holds the UI dumps, three screenshots and logcat.

| Check | Command | Result |
|---|---|---|
| Architecture boundaries, static (run locally) | `.github/scripts/check-architecture.sh --static-only` | Exit 0, "Architecture check passed." Also run against a planted `androidx.room` import in `:feature:focus` and a comment in `:core:domain`: exit 1 with two FAIL lines. The planted files were removed |
| Shell syntax (run locally) | `bash -n .github/scripts/process-death-smoke.sh` | Exit 0 |
| Architecture boundaries, with Gradle (CI, job `build`) | `.github/scripts/check-architecture.sh` | Passed |
| JVM unit tests (CI, job `build`) | `./gradlew :core:domain:test testDebugUnitTest` | Passed: 109 of 109. FocusRulesTest 19, RestoreTimingTest 9, ActiveSessionTest 3, FocusPresetTest 2, InMemoryFocusSessionRepositoryTest 42, FocusViewModelTest 34 |
| Lint (CI, job `build`) | `./gradlew lintDebug` | Passed |
| Debug build (CI, job `build`) | `./gradlew :app:assembleDebug` | Passed |
| Launch smoke (CI, job `emulator-launch`) | `.github/scripts/launch-smoke.sh` | Passed |
| Process death smoke (CI, job `emulator-launch`) | `.github/scripts/process-death-smoke.sh launch-evidence/process-death` | Passed. Session started through the UI, app sent to the background, process ended by `run-as kill -9` (SIGKILL while in the background), relaunch showed the restored session (status and cancel controls present), then cancelled through the dialog. No FATAL EXCEPTION |
| App instrumented tests (CI, job `emulator-launch`) | `./gradlew --continue :app:connectedDebugAndroidTest` | Passed: 3 (LaunchSmokeTest, CancelConfirmationTest, RotationTest) |
| Room instrumented tests (CI, job `emulator-launch`) | `./gradlew --continue :core:data:connectedDebugAndroidTest` | Passed: 39 (RoomFocusRepositoryTest 19, ProcessRestartTest 13, FocusDaoTest 6, MigrationTest 1) |
| Instrumented total | both commands above | 42 of 42 passed |
| Room schema export committed | CI step "Check exported Room schema is committed" | Run 2: not run as a failing check, the step still only warned. Run 3 (`4ecec68`): passed in strict mode, the step printed "Exported Room schema matches the committed files." |
| Physical device | none | Not run. No physical device |

Version checks done with HTTP requests on 2026-12-07 (read only): `maven-metadata.xml` for `androidx.room:room-runtime` lists 2.8.5 as `release`. The `.pom` files for `room-runtime`, `room-ktx`, `room-compiler`, `room-testing` and the plugin marker `androidx.room.gradle.plugin` at 2.8.5 return HTTP 200, as do `androidx.test:core` 1.7.0. Run 2 shows the build accepts Room 2.8.5 with Kotlin 2.2.21 and KSP 2.2.21-2.0.5.

## Architect agent findings

The architect agent's second pass found these defects, fixed before this record: an underscore catch parameter, clock and boot id lookups made inside the transaction, cancellation shielding that also covered waiting for the lock, a stored value that would stop the app from starting, tests that proved less than their names said, and gaps in the architecture script. Open items from that pass were the uncommitted schema JSON and whether KSP accepts `internal` database types. The build in run 2 compiled with `internal` database types, and the schema is now committed.

Items that were untested after round 1 (a caller cancelled mid-operation, a failed first load being retried) are covered in round 2 below.

## Round 2

Round 2 changed code and tests for the findings listed below (identifiers B01 to B04 and N01 to N08 are the numbers used in the round 2 work list; N02 has no separate entry in the round 2 report, so none is listed). The results are the run 4 and run 5 results above. Nothing in round 2 was built or run on the authoring machine, because builds were not allowed there. CI ran everything.

| Item | Change | Tests (all run in CI, run 5) |
|---|---|---|
| B01 reboot policy | `RestoreTiming` no longer takes a wall clock. The monotonic clock counts only within a confirmed same boot. Otherwise a running or paused session is interrupted with no credit and no completion record, and a one time notice (`InterruptedSession`, stored in `repository_meta`) is shown until dismissed. `dismissInterruption` was added to the contract. Starting a new session also clears the notice. | `RestoreTimingTest` rewritten (13). `ProcessRestartTest` rewritten (20) for reboot, unknown boot id, lower reading, wall clock jumps, notice persistence. Contract tests for same boot restart and dismissing nothing. `FocusViewModelTest` for the notice |
| B02 persistence failures | `RepositoryResult<T>` (`Success` or `Failed`) on every mutating call. `RepositoryStatus` on the state (Loading, Ready, Failed). A failed first load is `Failed`, never an empty Ready state, and `retry()` was added. The screen shows Loading, and Error with Retry, and Start is disabled until Ready. The ViewModel starts in Loading, which removes the Idle flash. | `RoomFailureAndCancellationTest` (9), failure cases in `RoomFocusRepositoryTest` (13) and `FocusViewModelTest` (46) |
| B03 history fields | Schema version 2. Completed sessions store planned length, start time, record time, local date at record time and zone id. The active session stores its start time. `ZoneProvider` added in the domain, `SystemZoneProvider` in `:app`. `Migration(1, 2)` is plain SQL and leaves the new fields null for old rows. | Contract tests for history fields, midnight, late reconciliation and zone change. `MigrationTest` (4), now opening both `1.json` and `2.json` |
| B04 schema file | `2.json` committed, copied unchanged from run 4 build output. | Strict schema step, run 5 |
| N01 cancellation | Tests for cancellation while waiting for the lock, after taking it, and during a suspended DAO call. | `RoomFailureAndCancellationTest` |
| N03 stable codes | Presets and statuses stored as stable integer codes, 0 for unknown. Unreadable completed rows are kept and counted. An unreadable active row is cleared with a notice. | `UnreadableRowsTest` (4), `FocusDaoTest.codesAreFixedAndRoundTrip`, migration tests |
| N04 singleton rows | `slot` has no default. Database triggers reject any slot other than 1 on insert and update, for fresh and migrated databases. | `FocusDaoTest` (10), trigger count in `MigrationTest` |
| N05 architecture factory | `RoomFocusRepository` is `internal`. `FocusRepositoryFactory` returns `FocusSessionRepository`. No Hilt in `:core:data`. `:app` binds a singleton. `check-architecture.sh` checks that Room declarations are `internal`. | Architecture check, run 5 |
| N06 shared contract tests | `java-test-fixtures` in `:core:domain` with one abstract contract suite and shared fakes, run by `InMemoryContractTest` (JVM) and `RoomContractTest` (instrumented). No new module. | `InMemoryContractTest` 23, `RoomContractTest` 23 |
| N07 documentation | README, CLAUDE.md, the architecture decision and this record updated. | Documentation only, not a test |
| N08 wider device matrix | Not done in this PR. Recorded as a release gate before `main`: API 26, API 36, a physical device, process death while paused, expiry while the process is dead, a real reboot, and offline history. | NOT RUN |

Also in round 2: the architecture check fails closed and has its own test (`.github/scripts/test-check-architecture.sh`, 14 cases). The process death smoke has a strict background kill scenario and a separate force-stop scenario. The `:app` instrumented tests wait for Start to be enabled.

Skipped in round 2: no Compose UI test for the Loading, Error or notice layouts (the app tests have no way to drive a failing repository), and no instrumented test that corrupts a real database file to fail the first load. The failing DAO and a closed database stand in for it.

## Manual interventions

Run 1 failed in the process death smoke script and was fixed in `d518504` (see run history). `1.json` was copied unchanged from run 2 output and `2.json` unchanged from run 4 output into `core/data/schemas/`. The maintainer commits the changes.

## Known limitations

- No foreground service or notification: a killed process does not alert the user when the session ends.
- After a reboot, or when the boot cannot be confirmed, an active session is interrupted with no credit. Time while the device was off never counts as focus time. On a device where the boot count is unreadable, every process death with an active session ends that session as interrupted.
- The reboot path is covered by unit tests and a simulated restart only. The real process kill is covered by the smoke script (SIGKILL while in the background, and a separate force-stop scenario, run 5). No real reboot test exists.
- No physical device run.
- Results are from one emulator image (API 34, `google_apis`, x86_64). The wider device matrix (N08) is a release gate before `main` and is not done.
- No Compose UI test covers the Loading, Error or interruption notice layouts. Their state logic is covered by `FocusViewModelTest`.
- The failing path of the schema gate was exercised for real in run 4: the step failed because `2.json` was not yet committed, and it passed in run 5 after `2.json` was copied unchanged from the run 4 build output.

## Verdict

| Acceptance criterion | Verdict |
|---|---|
| Completed sessions survive process termination | PASS on emulator (RoomFocusRepositoryTest, ProcessRestartTest, both process death scenarios, run 5). Physical device NOT RUN |
| Running and paused sessions recover correctly | PASS on emulator within the same boot (ProcessRestartTest, RestoreTimingTest, process death smoke restored a running session in both scenarios, run 5). After a reboot or an unconfirmed boot the session is interrupted with no credit: covered by unit and simulated restart tests. Real reboot NOT RUN. Physical device NOT RUN |
| One session produces at most one completion record | PASS in CI (contract suite, RoomFocusRepositoryTest and FocusDaoTest, run 5) |
| Transaction and database tests pass | PASS in CI (`:core:data` 83 of 83, run 5), including failure, cancellation, unreadable row and migration from version 1 to 2 (MigrationTest 4 of 4) |
| Persistence failures are reported, not hidden | PASS in CI at repository and ViewModel level (RoomFailureAndCancellationTest, FocusViewModelTest, run 5). The Loading and Error layouts have no UI test |
| Features do not import Room implementations | PASS (architecture check with Gradle and its self test, run 5) |
| Exported schema fails CI when missing or changed | PASS in CI. The failing path was exercised for real in run 4 (`2.json` not yet committed) and the step passed in run 5 |
| Wider device matrix (N08) | NOT RUN. Release gate before `main` |

Overall: PASS in CI and on an API 34 emulator for run 5 (`50b0019`): 150 of 150 JVM tests, 86 of 86 instrumented tests, the architecture check and its self test, the strict schema check, lint and the debug build. The physical device test is NOT RUN. The real reboot test is NOT RUN. The wider device matrix is NOT RUN. Approved by: pending.
