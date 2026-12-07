# FG-03: Room persistence and process death recovery

Date: 2026-12-07
App commit: CI results below are for `4ecec68` (run 3), `d518504` (run 2) and `fad83c2` (run 1) on `feature/fg-03-room-persistence`, created from `beta`. The commit that adds the run 3 results to this record changes documentation only, so no CI result is claimed for it beyond the run 3 results at `4ecec68`
Toolkit commit: 527d975bc0565fdd946471d99635b95b1227117a
Claude Code version: 2.1.332
Claude model: claude-sonnet-5-5

## Capability invoked

- Skill: none invoked. The structure was decided in `docs/architecture/001-architecture-decision.md`, which this change updates.
- Agent: `android-agent-toolkit:android-architect`, invoked twice, read-only: before editing (where Room lives, atomicity over transactions, restore timing) and on the finished working tree.
- Toolkit gap: a Room persistence capability is planned in the toolkit and is not available at this pin, so the main Claude Code session wrote the Room code (gap id FG-GAP-06). Project inspection (`aat inspect`) is also not available at this pin (FG-GAP-04), so no static project discovery ran.

Highest evidence level reached: build, JVM tests and emulator tests ran in CI (see Verification). No physical device run.

## Design summary

- `:core:data` is now an Android library (namespace `org.synchz.focusgarden.core.data`) with Room 2.8.5 and KSP. Room types are `internal` and Room is an `implementation` dependency. `:app` obtains the repository through `RoomFocusRepository.create(...)`.
- `RoomFocusRepository` runs every operation under one mutex and in one Room transaction, and publishes one snapshot after the commit. Completions have the session id as primary key and are inserted with IGNORE. Session ids and the acknowledgement mark are stored in a one-row meta table.
- After process death a running session is restored by the pure function `RestoreTiming` in `:core:domain`: monotonic delta in the same boot, wall clock delta (clamped to 0) after a reboot, nothing for a paused session. Boot detection uses `Settings.Global.BOOT_COUNT`, with the monotonic comparison as the fallback when it is unavailable.
- `:feature:focus` has one small change: test tag semantics (`testTagsAsResourceId`) on the cancel confirmation dialog surface, so uiautomator can see the dialog tags. No new dependency. Feature dependencies are unchanged and it still does not import Room or `:core:data`.

## Files changed

- Build: `gradle/libs.versions.toml` (Room 2.8.5, room plugin, androidx test core), `build.gradle.kts`, `core/data/build.gradle.kts`.
- Domain: `WallClock`, `BootIdentity`, `RestoreTiming` (new). Test: `RestoreTimingTest`.
- Data: `RoomFocusRepository`, `room/FocusDatabase`, `room/FocusDao`, `room/ActiveSessionEntity`, `room/CompletedSessionEntity`, `room/RepositoryMetaEntity`. Instrumented tests in `core/data/src/androidTest`: `FocusDaoTest`, `RoomFocusRepositoryTest`, `ProcessRestartTest`, `MigrationTest`, `TestFixtures`. `InMemoryFocusSessionRepository` and its unit tests are kept.
- App: `di/DataModule` (changed), `time/SystemWallClock`, `time/SettingsBootIdentity` (new), `MainActivity` (test tags as resource ids).
- CI and scripts: `.github/workflows/android-ci.yml`, `.github/scripts/check-architecture.sh` (Room rules), `.github/scripts/process-death-smoke.sh` (new; fixed after run 1, see run history).
- Docs: `docs/architecture/001-architecture-decision.md`, this record. `README.md` and `CLAUDE.md` were not changed: neither says data is in memory.
- `:feature:focus`: the dialog surface change described above.
- Schema: `core/data/schemas/org.synchz.focusgarden.core.data.room.FocusDatabase/1.json` (3 tables), copied unchanged from the output of CI run 47775578961.
- CI: the step "Check exported Room schema is committed" now fails the build (`::error::` and `exit 1`) when the schema is missing or changed.

## Verification

Local Gradle: not run. Reason: this machine is shared and builds are not allowed in this window. Builds and tests ran in GitHub Actions.

### CI run history

| Run | Commit | Result | Notes |
|---|---|---|---|
| 1: 47774481789 | `fad83c2` | Failure | Job `build`: success. Job `emulator-launch`: failure in `process-death-smoke.sh` step 5. uiautomator could not see the confirm tag because the dialog is a separate window. Also `am kill` did not end the process, so the script fell back to force-stop. |
| 2: 47775578961 | `d518504` | Success | Fix for run 1: `testTagsAsResourceId` on the dialog surface, and the process is killed with `run-as kill -9` while the app is in the background. Details below. |
| 3: 47776772109 | `4ecec68` | Success | Committed Room schema and the strict schema step. Both jobs passed, including the schema check, which ran for the first time. Details below. |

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

## Review findings

The architect agent's second pass found these defects, fixed before this record: an underscore catch parameter, clock and boot id lookups made inside the transaction, cancellation shielding that also covered waiting for the lock, a stored value that would stop the app from starting, tests that proved less than their names said, and gaps in the architecture script. Open items from that pass were the uncommitted schema JSON and whether KSP accepts `internal` database types. The build in run 2 compiled with `internal` database types, and the schema is now committed.

Not tested: a caller cancelled mid-operation, a collector never seeing a half state, a failed first load being retried.

## Manual interventions

Run 1 failed in the process death smoke script and was fixed in `d518504` (see run history). The schema file was copied unchanged from run 2 output into `core/data/schemas/`. The maintainer reviews and commits the change.

## Known limitations

- No foreground service or notification: a killed process does not alert the user when the session ends.
- After a reboot the time spent is estimated from the wall clock, which is wrong if the user changed the clock. A reboot with no boot count and a device that has run longer than before cannot be detected. Time while the device was off counts as focus time.
- The screen can flash Idle for a few milliseconds at start-up, before the stored session loads.
- The reboot path is covered by unit tests and a simulated restart only. The real process kill is covered by the smoke script, which passed on an API 34 emulator in run 2 (SIGKILL while the app was in the background). No real reboot test exists.
- No physical device run.
- The schema is committed and the strict CI step passed in run 3. That run only shows the schema matches; the step has not yet been seen failing on a changed schema. Only one schema version (1) exists, so the migration test cannot exercise a real migration.
- Results are from one emulator image (API 34, `google_apis`, x86_64).

## Verdict

| Acceptance criterion | Verdict |
|---|---|
| Completed sessions survive process termination | PASS on emulator (RoomFocusRepositoryTest, ProcessRestartTest, process death smoke, run 2). Not run on a physical device |
| Running and paused sessions recover correctly | PASS on emulator (ProcessRestartTest, RestoreTimingTest, process death smoke restored a running session, run 2). Real reboot not tested. Not run on a physical device |
| One session produces at most one completion record | PASS in CI (RoomFocusRepositoryTest and FocusDaoTest, run 2) |
| Transaction and database tests pass | PASS in CI (:core:data 39 of 39, run 2). Migration covered only for schema version 1 |
| Features do not import Room implementations | PASS (architecture check with Gradle in run 2, and static check run locally) |
| Exported schema fails CI when missing or changed | PASS in CI (run 3, `4ecec68`): the strict step reported "Exported Room schema matches the committed files." The failing path on a changed schema was not exercised |

Overall: PASS in CI and on an API 34 emulator for run 3 (`4ecec68`), including the strict schema check, 109 of 109 JVM tests and 42 of 42 instrumented tests. The physical device test is NOT RUN. Approved by: pending.
