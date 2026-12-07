# FG-04: Focus screen polish

Date: 2026-12-07
App commit: not yet committed. The change is a working tree on `feature/fg-04-focus-polish`, cut from `beta`. The commit hash and the CI run are added after the maintainer commits and CI runs
Toolkit commit: 527d975bc0565fdd946471d99635b95b1227117a
Claude Code version: 2.1.332
Claude model: claude-sonnet-5-5

## Capability invoked

- Skill: none.
- Agent: `android-agent-toolkit:android-architect`, invoked twice, read-only: before editing (placement of theme tokens, reduced motion detection and the completion animation state) and on the finished working tree. Its findings and what was done with each are in the section "Boundary findings".
- Toolkit gaps: UI and visual verification capabilities are planned in the toolkit and not available at this pin (FG-GAP-07 automated testing, FG-GAP-08 device verification). The main Claude Code session wrote the Compose code and tests, and no toolkit capability produced screenshots or ran the UI.

Highest evidence level reached: level 1 for the files written. Nothing was built or run on the machine that wrote the change (see Verification). No physical device run.

## Design summary

- Theme (`:app`, `ui/theme`): full Material 3 light and dark color schemes, no dynamic color, a defined type scale (`displayMedium` is the timer, with tabular figures), shapes. `themes.xml` and `values-night/themes.xml` set a window background equal to the Compose background and transparent system bars. `MainActivity` already called `enableEdgeToEdge()` before `super.onCreate` and the screen uses `safeDrawingPadding`, so it was not changed.
- Launcher icon (`:app`): adaptive icon from vector drawables only (sprout foreground, color background, monochrome layer), `mipmap-anydpi-v26` for `ic_launcher` and `ic_launcher_round`, referenced from the manifest. No PNG files.
- Timer ring: the arc moves linearly between ticks toward the value expected at the next tick, never backwards while counting down, and snaps when the session changes. With `reduceMotion` it shows each tick as a step.
- Controls: filled button for the main action, outlined for secondary, error colored filled button for Discard session in the dialog, text button for the safe choice. Minimum 48dp touch targets (56dp high for the main action). Length choices are a custom chip with the radio button role, a state description, and a check mark plus fill plus bold label for selection. Spacing comes from the internal `FocusSpacing` object.
- Completion animation: a sprout grows and the ring fills once per completion id. The last celebrated id is saved with `rememberSaveable`. It plays only when the composition watched a session run, so recreation and process restore show the finished state. With `reduceMotion` it shows the finished state at once.
- Accessibility: ring `contentDescription` in words ("12 minutes 34 seconds remaining" when not counting down, whole minutes while running so it changes once a minute, "Session complete" at the end), headings on the title and dialog title, one live region status line chosen by `liveStatusOf`, labelled dialog buttons.
- Font scale: presets and controls wrap (`FlowRow`), both layouts scroll, the dialog text scrolls, the digits grow with the font scale as far as they fit in the ring.
- `:core:designsystem` stays deferred (ADR updated). `FocusUiState` gained `completionId`, set by `FocusViewModel` from the unacknowledged completion. No domain or data behavior changed.

## Contrast pairs (computed)

The pairs below were computed with a throwaway script while choosing the colors, and are asserted by `ContrastTest` in CI. Text pairs need 4.5 to 1, graphics 3 to 1. In both light and dark schemes: onPrimary on primary, onPrimaryContainer on primaryContainer, onSecondary on secondary, onSecondaryContainer on secondaryContainer, onTertiary on tertiary, onTertiaryContainer on tertiaryContainer, onError on error, onErrorContainer on errorContainer, onBackground on background, onSurface on surface, onSurfaceVariant on surfaceVariant and on surface, error and primary text on surface, onSurface and onSurfaceVariant on the dialog surface (surfaceContainerHigh), inverseOnSurface on inverseSurface. Graphics: outline on surface, primary and tertiary on the ring track, primary on surface (selected chip border). The script printed OK for all 38 pairs it covered (a subset of the test) with no failures. The exact ratios are printed by the unit test only when it fails, so the numbers are not recorded here.

## Files changed

- `:app` main: `ui/theme/{Color,Theme,Type,Shape}.kt`, `res/values/{colors,themes}.xml`, `res/values-night/{colors,themes}.xml`, `res/drawable/ic_launcher_{foreground,monochrome}.xml`, `res/mipmap-anydpi-v26/ic_launcher{,_round}.xml`, `AndroidManifest.xml`, `build.gradle.kts` (adds `testImplementation(libs.junit)`, a version already in the catalog).
- `:app` tests: `src/test/.../ui/theme/{ContrastTest,ThemeResourcesTest}.kt`. `src/androidTest/.../{FocusScreenTestHost,FocusScreenLayoutTest,FocusScreenAccessibilityTest,FocusScreenMotionTest,ThemeSchemeTest}.kt`.
- `:feature:focus` main: `FocusScreen`, `TimerRing`, `FocusControls`, `CompletionCelebration`, `FocusSemantics`, `FocusSpacing`, `LiveStatus`, `ReducedMotion`, `RingMotion`, `SpokenTime`, `FocusUiState`, `FocusViewModel` (one line: `completionId`), `FocusTestTags` (additions only), `res/values/strings.xml`.
- `:feature:focus` tests: `src/test/.../{SpokenTimeTest,RingMotionTest,ReducedMotionTest,CelebrationRulesTest,LiveStatusTest}.kt`.
- Docs: `README.md`, `CLAUDE.md`, `CONTRIBUTING.md`, `docs/architecture/001-architecture-decision.md`, `docs/verification/README.md`, this record.
- No new dependency and no catalog change. No `.github/` file was touched by this change. The existing emulator job runs `:app:connectedDebugAndroidTest`, which now includes the new Compose tests.

## Verification

Local Gradle, emulator and adb: not run. Reason: this machine is shared and builds are not allowed in this window. Every CI command below is run in CI on this PR, result recorded after the run. No result is claimed here.

| Check | Command | Result |
|---|---|---|
| Architecture check self test | `.github/scripts/test-check-architecture.sh` | Run in CI on this PR, result recorded after the run |
| Architecture boundaries | `.github/scripts/check-architecture.sh` | Run in CI on this PR, result recorded after the run |
| JVM unit tests (new: `SpokenTimeTest`, `RingMotionTest`, `ReducedMotionTest`, `CelebrationRulesTest`, `LiveStatusTest` in `:feature:focus`; `ContrastTest`, `ThemeResourcesTest` in `:app`) | `./gradlew :core:domain:test testDebugUnitTest` | Run in CI on this PR, result recorded after the run |
| Room schema check | CI step "Check exported Room schema is committed" | Run in CI on this PR, result recorded after the run (no schema change in this PR) |
| Lint, no baseline | `./gradlew lintDebug` | Run in CI on this PR, result recorded after the run |
| Debug build | `./gradlew :app:assembleDebug` | Run in CI on this PR, result recorded after the run |
| Existing smokes (launch, process death strict and force-stop) | scripts in `.github/scripts` | Run in CI on this PR, result recorded after the run |
| Instrumented tests (new Compose tests: `FocusScreenLayoutTest` 14, `FocusScreenAccessibilityTest` 12, `FocusScreenMotionTest` 6, `ThemeSchemeTest` 1) | `./gradlew --continue :app:connectedDebugAndroidTest :core:data:connectedDebugAndroidTest` | Run in CI on this PR, result recorded after the run |
| Before and after screenshots, recording | produced by a CI job | Attached after the run. Not available now |
| Physical device | none | NOT RUN. No physical device |
| TalkBack | none | Not run. Nobody listened to the screen with TalkBack. Only semantics are asserted in Compose tests |
| 200% font scale on a real device | none | Not run. Only emulator Compose tests with a forced font scale |
| Real reboot | none | Not run, unchanged from FG-03 |

## Boundary findings

Pre-implementation (agent, read-only): no rule violated. It advised that the play-once state is better held in the ViewModel or `FocusRoute`. This change keeps it in the composition, as the task required (`rememberSaveable`, keyed on the completion id), because it is state of the animation only, reads no clock and changes nothing in the domain. This is recorded in the ADR. The agent also advised updating the ADR first, noting that CI emulators run with animations disabled, and documenting the public test keys. All three were done.

Post-implementation (agent, read-only): no boundary violation, test tags and texts relied on by the smoke scripts kept. It found a duplicated "Paused" label, a paused ring that could lead the digits by one tick, timer digits that could touch the ring stroke in a short landscape window, and an unused import. All four were fixed. Findings it left open: ring and time text are read separately by a screen reader (the time text must stay visible to the smoke script), and the portrait test window needs an emulator at least 640dp tall.

## Manual interventions

None. No local build was possible. The maintainer commits and pushes.

## Known limitations

- Animation behavior is asserted with the Compose test clock and counters. The CI emulator has animations switched off (animator scale 0), which the Compose test environment may or may not honor, so the tests do not assert partial progress of a tween. Whether the animations look smooth was not seen by anyone.
- The two public semantics keys exist for tests.
- The celebration plays again if the user keeps the screen open and a background expiry is reconciled when the app returns to the foreground in the same process, because the screen watched the session run. After process death it does not play.
- The N08 device matrix is still the gate before `main`.

## Verdict
NOT RUN. Nothing was built or executed on this machine. The verdict changes to PASS or FAIL only after the CI run on this PR is recorded here.
Approved by:
