# Focus Garden: instructions for Claude Code

## Project summary

Focus Garden is an offline-first Android app (Kotlin, Jetpack Compose) that turns completed focus sessions into a growing virtual garden. It has three screens: Focus (timer), Garden (one plant per completed session) and History (sessions, totals, seven-day chart). There is no network, no backend and no runtime language model.

- Application ID: `org.synchz.focusgarden`
- Min SDK 26, target SDK 36, compile SDK 36, JDK 17

Current status: bootstrap. There is no app code yet.

## Module plan

To be recorded by the architecture decision (`docs/architecture/001-architecture-decision.md`, added by the architecture PR). Do not create modules before that record exists. Constraint already fixed: the domain module is pure Kotlin.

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

Every PR adds a record under `docs/verification/` (template in `docs/verification/README.md`). Report a check as passed only with its command and result. A check that did not run is "not run", with the reason. Never commit raw session transcripts or personal configuration such as `.claude/settings.local.json`.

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

- Architecture decision record: `docs/architecture/001-architecture-decision.md` (to be added by the architecture PR). Read it before adding a module or a cross-module dependency. Changing the structure means updating the record first.
- Use the architecture skill, by its plugin name, when establishing or revisiting the module structure. Use the architect agent, by its plugin name, when a second opinion or a boundary review is wanted; it reports and does not edit.
- Report a build, test or device check as passed only with the command and its result. A check that could not run is "not run", with the reason.

### Project facts

- Base package: `org.synchz.focusgarden`
- Build command: `./gradlew :app:assembleDebug`
- Unit test command: `./gradlew testDebugUnitTest`
- Environment notes: JDK 17, Android SDK 36, CI on GitHub Actions. The workstation used so far has JDK 21 and does not run Gradle; CI does the builds.
