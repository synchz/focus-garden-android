# FG-03: Room persistence and process death recovery

Date: 2026-12-07
App commit: not committed yet when this record was written (working tree on `feature/fg-03-room-persistence`, created from `beta`)
Toolkit commit: 527d975bc0565fdd946471d99635b95b1227117a
Claude Code version: 2.1.332
Claude model: claude-sonnet-5-5

## Capability invoked

- Skill: none invoked. The structure was decided in `docs/architecture/001-architecture-decision.md`, which this change updates.
- Agent: `android-agent-toolkit:android-architect`, invoked twice, read-only: before editing (where Room lives, atomicity over transactions, restore timing) and on the finished working tree.
- Toolkit gap: a Room persistence capability is planned in the toolkit and is not available at this pin, so the main Claude Code session wrote the Room code (gap id FG-GAP-06). Project inspection (`aat inspect`) is also not available at this pin (FG-GAP-04), so no static project discovery ran.

Highest evidence level reached: 3 (agent invoked, output recorded). Levels 4 and 5 are not reached: nothing was built or run.

## Design summary

- `:core:data` is now an Android library (namespace `org.synchz.focusgarden.core.data`) with Room 2.8.5 and KSP. Room types are `internal` and Room is an `implementation` dependency. `:app` obtains the repository through `RoomFocusRepository.create(...)`.
- `RoomFocusRepository` runs every operation under one mutex and in one Room transaction, and publishes one snapshot after the commit. Completions have the session id as primary key and are inserted with IGNORE. Session ids and the acknowledgement mark are stored in a one-row meta table.
- After process death a running session is restored by the pure function `RestoreTiming` in `:core:domain`: monotonic delta in the same boot, wall clock delta (clamped to 0) after a reboot, nothing for a paused session. Boot detection uses `Settings.Global.BOOT_COUNT`, with the monotonic comparison as the fallback when it is unavailable.
- `:feature:focus` is unchanged: no source file and no build file change.

## Files changed

- Build: `gradle/libs.versions.toml` (Room 2.8.5, room plugin, androidx test core), `build.gradle.kts`, `core/data/build.gradle.kts`.
- Domain: `WallClock`, `BootIdentity`, `RestoreTiming` (new). Test: `RestoreTimingTest`.
- Data: `RoomFocusRepository`, `room/FocusDatabase`, `room/FocusDao`, `room/ActiveSessionEntity`, `room/CompletedSessionEntity`, `room/RepositoryMetaEntity`. Instrumented tests in `core/data/src/androidTest`: `FocusDaoTest`, `RoomFocusRepositoryTest`, `ProcessRestartTest`, `MigrationTest`, `TestFixtures`. `InMemoryFocusSessionRepository` and its unit tests are kept.
- App: `di/DataModule` (changed), `time/SystemWallClock`, `time/SettingsBootIdentity` (new), `MainActivity` (test tags as resource ids).
- CI and scripts: `.github/workflows/android-ci.yml`, `.github/scripts/check-architecture.sh` (Room rules), `.github/scripts/process-death-smoke.sh` (new).
- Docs: `docs/architecture/001-architecture-decision.md`, this record. `README.md` and `CLAUDE.md` were not changed: neither says data is in memory.
- Not in this change: `core/data/schemas/` (see Known limitations).

## Verification

Local Gradle: not run. Reason: this machine is shared and builds are not allowed in this window. Builds and tests run in GitHub Actions.

| Check | Command | Exit code | Result |
|---|---|---|---|
| Architecture boundaries, static (run locally) | `.github/scripts/check-architecture.sh --static-only` | 0 | "Architecture check passed." Also run against a planted `androidx.room` import in `:feature:focus` and a comment in `:core:domain`: exit 1 with two FAIL lines. The planted files were removed |
| Shell syntax | `bash -n .github/scripts/process-death-smoke.sh` | 0 | Syntax ok. The script itself was not run |
| Workflow syntax | YAML parse of `android-ci.yml` | 0 | Parses. Not run by GitHub yet |
| Architecture boundaries, with Gradle | `.github/scripts/check-architecture.sh` | not run | Run in CI on this PR, result recorded after the run |
| JVM unit tests (domain incl. `RestoreTimingTest`, in-memory repository, ViewModel) | `./gradlew :core:domain:test testDebugUnitTest` | not run | Run in CI on this PR, result recorded after the run |
| Lint | `./gradlew lintDebug` | not run | Run in CI on this PR, result recorded after the run |
| Debug build | `./gradlew :app:assembleDebug` | not run | Run in CI on this PR, result recorded after the run |
| Room schema export committed | CI step "Check exported Room schema is committed" | not run | Run in CI on this PR, result recorded after the run |
| Launch smoke | `.github/scripts/launch-smoke.sh` | not run | Run in CI on this PR, result recorded after the run |
| Process death smoke | `.github/scripts/process-death-smoke.sh launch-evidence/process-death` | not run | Run in CI on this PR, result recorded after the run |
| App instrumented tests | `./gradlew --continue :app:connectedDebugAndroidTest` | not run | Run in CI on this PR, result recorded after the run |
| Room instrumented tests (DAO, repository, transaction failure, duplicate and concurrent completion, process restart, reboot fallback, migration helper) | `./gradlew --continue :core:data:connectedDebugAndroidTest` | not run | Run in CI on this PR, result recorded after the run |
| Physical device | none | not run | No physical device |

Version checks done with HTTP requests on 2026-12-07 (read only): `maven-metadata.xml` for `androidx.room:room-runtime` lists 2.8.5 as `release`. The `.pom` files for `room-runtime`, `room-ktx`, `room-compiler`, `room-testing` and the plugin marker `androidx.room.gradle.plugin` at 2.8.5 return HTTP 200, as do `androidx.test:core` 1.7.0. That the build accepts Room 2.8.5 with Kotlin 2.2.21 and KSP 2.2.21-2.0.5 is unproven until CI.

## Review findings

The architect agent's second pass found these defects, fixed before this record: an underscore catch parameter, clock and boot id lookups made inside the transaction, cancellation shielding that also covered waiting for the lock, a stored value that would stop the app from starting, tests that proved less than their names said, and gaps in the architecture script. Open items from that pass: the schema JSON is not committed (needs the first CI run), and nothing here was compiled, including whether KSP accepts `internal` database types.

Not tested: a caller cancelled mid-operation, a collector never seeing a half state, a failed first load being retried.

## Manual interventions

None during the build, because no build ran. The maintainer must commit `core/data/schemas/` from the CI artifact after the first run, and record the CI results in the table above.

## Known limitations

- No foreground service or notification: a killed process does not alert the user when the session ends.
- After a reboot the time spent is estimated from the wall clock, which is wrong if the user changed the clock. A reboot with no boot count and a device that has run longer than before cannot be detected. Time while the device was off counts as focus time.
- The screen can flash Idle for a few milliseconds at start-up, before the stored session loads.
- The reboot path is covered by unit tests and a simulated restart only. The real process kill is covered by the smoke script, which has not run yet. No real reboot test exists.
- No physical device run.
- The exported schema is not committed yet, so the migration test only checks a schema generated in the same build until it is.

## Verdict

| Acceptance criterion | Verdict |
|---|---|
| Completed sessions survive process termination | PENDING CI |
| Running and paused sessions recover correctly | PENDING CI |
| One session produces at most one completion record | PENDING CI |
| Transaction and database tests pass | PENDING CI |
| Features do not import Room implementations | PENDING CI (static check passed locally, see above) |

Overall: NOT RUN (no build or test has run). Approved by: pending.
