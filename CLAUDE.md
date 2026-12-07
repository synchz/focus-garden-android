# Focus Garden: instructions for Claude Code

## Project summary

Focus Garden is an offline-first Android app (Kotlin, Jetpack Compose) that turns completed focus sessions into a growing virtual garden. It has three screens: Focus (timer), Garden (one plant per completed session) and History (sessions, totals, seven-day chart). There is no network, no backend and no runtime language model.

- Application ID: `org.synchz.focusgarden`
- Min SDK 26, target SDK 36, compile SDK 36, JDK 17

Current status: the four-module structure is in place and the Focus screen works (presets, start, pause, resume, cancel with confirmation, completion once, rotation and landscape layout) on an in-memory repository. Not built yet: Room persistence and process death recovery (next), UI polish, Garden, History, release. Do not describe those as done.

## Modules

Recorded in `docs/architecture/001-architecture-decision.md`. Read it before adding a module or a cross-module dependency, and update it first when the structure changes.

| Module | Kind | May depend on |
|---|---|---|
| `:app` | Android application (Hilt, KSP) | `:feature:focus`, `:core:domain`, `:core:data` |
| `:feature:focus` | Android library (Compose, Hilt, KSP) | `:core:domain` |
| `:core:domain` | Pure Kotlin JVM | no project module |
| `:core:data` | Kotlin JVM, in-memory repository for now | `:core:domain` |

Rules:

- `:core:domain` has no Android, Compose, Hilt or persistence dependency.
- `:feature:focus` never depends on `:core:data` or on another feature.
- Only `:app` binds contracts to implementations (`di/DataModule.kt`).
- No `:core:designsystem` yet. Add it when a second feature needs shared UI.
- `.github/scripts/check-architecture.sh` checks these rules.

## Where things live

All paths are under the module's `src/main`.

- State machine: `FocusRules` in `:core:domain`. Pure functions that take a clock reading. Disallowed transitions return null.
- Repository contract: `FocusSessionRepository` in `:core:domain`. Pause, resume and cancel take the expected session id, checked in the same atomic step as the change, and return a `SessionMutationResult`. The repository owns completion acknowledgement (`acknowledgeCompletion`, `FocusRepositoryState.lastAcknowledgedCompletionId`), so a recreated screen does not replay a completion.
- Implementation: `InMemoryFocusSessionRepository` in `:core:data`. It applies the rules under one lock and publishes one `FocusRepositoryState` snapshot per transition.
- Clock: `Clock` in `:core:domain`. `ElapsedRealtimeClock` (`SystemClock.elapsedRealtime()`) in `:app` is the bound one. `NanoTimeClock` in `:core:data` is not bound, because it stops in deep sleep on Android.
- ViewModel and ticker: `FocusViewModel` in `:feature:focus`. The ticker only triggers a redraw and asks the repository to complete an expired session. Remaining time is recomputed from the clock.
- UI: `FocusScreen`, `FocusUiState`, `TimerRing` in `:feature:focus`.
- Test tags: `FocusTestTags` in `:feature:focus`. Use them in UI tests.
- Instrumented tests: `app/src/androidTest` (`LaunchSmokeTest`, `CancelConfirmationTest`, `RotationTest`).

## Coding rules

- Make composables stateless where practical: state in, events out.
- Use one immutable UI state type per feature.
- Collect Flows in a lifecycle-aware way (for example `collectAsStateWithLifecycle`).
- ViewModels depend on domain contracts (interfaces), not on DAOs.
- The domain module stays pure Kotlin, with no Android dependencies.
- Inject clocks and dispatchers. Do not call system time or hard-code dispatchers in logic.
- The timer measures elapsed time through an injected monotonic clock, not wall-clock time.
- Test with fakes rather than mocks where practical.

## Branch flow

- Feature and fix branches start from `beta` and merge into `beta` by PR.
- `beta` merges into `develop` by PR.
- `develop` merges into `main` only after a physical-device test passes and the maintainer approves.
- Branch names: `feature/fg-NN-short-name`. One PR per step. Never force-push. Do not commit or push unless asked.

See `CONTRIBUTING.md`.

## Verification rule

Every PR adds a record `docs/verification/FG-NN-short-name.md` (template in `docs/verification/README.md`). Report a check as passed only with its command and result. A check that did not run is "not run", with the reason. Never commit raw session transcripts or personal configuration such as `.claude/settings.local.json`.

## Android toolkit assets

Installed from android-agent-toolkit, revision `527d975` (full commit `527d975bc0565fdd946471d99635b95b1227117a`, version 0.1.0-alpha.1), on 2026-12-06.

Installed how: plugin (local marketplace).

| Asset | Plugin name | Use |
|---|---|---|
| Architecture skill | `android-agent-toolkit:android-select-architecture` | Select, record and scaffold the module structure |
| Architect agent | `android-agent-toolkit:android-architect` | Read-only boundary recommendations and reviews |

Install one way only. If the app also has `.claude/agents/android-architect.md`, that project copy shadows the plugin agent.

Local plugin: treat the toolkit clone as a versioned dependency at the recorded revision. Do not edit it casually; change the toolkit upstream and move the clone to the new revision deliberately.

### Working rules

- Architecture decision record: `docs/architecture/001-architecture-decision.md`. Read it before adding a module or a cross-module dependency. Changing the structure means updating the record first.
- Use the architecture skill, by its plugin name, when establishing or revisiting the module structure. Use the architect agent, by its plugin name, when a second opinion or a boundary review is wanted; it reports and does not edit.
- Report a build, test or device check as passed only with the command and its result. A check that could not run is "not run", with the reason.

### Project facts

- Base package: `org.synchz.focusgarden`
- Build: `./gradlew :app:assembleDebug`
- Unit tests: `./gradlew :core:domain:test :core:data:test testDebugUnitTest`
- Lint: `./gradlew lintDebug`
- Instrumented tests (needs a running emulator or device): `./gradlew :app:connectedDebugAndroidTest`
- Architecture check: `.github/scripts/check-architecture.sh`
- CI (`.github/workflows/android-ci.yml`): job `build` runs the architecture check, unit tests, lint and the debug APK with a checksum. Job `emulator-launch` runs an API 34 emulator, the launch smoke script and the three instrumented tests.
- Environment notes: JDK 17, Android SDK 36, CI on GitHub Actions. The workstation used so far has JDK 21 and does not run Gradle; CI does the builds.
