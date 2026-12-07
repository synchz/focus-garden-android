# FG-04: Focus screen polish

Date: 2026-12-07
App commit: branch `feature/fg-04-focus-polish`, cut from `beta`. CI run 47822356282 at head b9abe52 is recorded below. Earlier run 47803806371 at head 3a6831f covers the code state before the review-round changes (see CI history). The capture-script change in this commit (an app ANR or crash dialog is marked FAILED, not recovered) is not part of run 47822356282
Toolkit commit: 527d975bc0565fdd946471d99635b95b1227117a
Claude Code version: 2.1.332
Claude model: claude-sonnet-5-5

## Capability invoked

- Skill: none.
- Agent: `android-agent-toolkit:android-architect`, invoked twice, read-only: before editing (placement of theme tokens, reduced motion detection and the completion animation state) and on the finished working tree. Its findings and what was done with each are in the section "Boundary findings".
- Toolkit gaps: UI and visual verification capabilities are planned in the toolkit and not available at this pin (FG-GAP-07 automated testing, FG-GAP-08 device verification). The main Claude Code session wrote the Compose code and tests, and no toolkit capability produced screenshots or ran the UI.

Highest evidence level reached: CI run on an API 34 emulator (run 47822356282 at head b9abe52). Nothing was built or run on the machine that wrote the change. No physical device run.

## Design summary

- Theme (`:app`, `ui/theme`): full Material 3 light and dark color schemes, no dynamic color, a defined type scale (`displayMedium` is the timer, with tabular figures), shapes. `themes.xml` and `values-night/themes.xml` set a window background equal to the Compose background and transparent system bars. `MainActivity` already called `enableEdgeToEdge()` before `super.onCreate` and the screen uses `safeDrawingPadding`, so it was not changed.
- Launcher icon (`:app`): adaptive icon from vector drawables only (sprout foreground, color background, monochrome layer), `mipmap-anydpi-v26` for `ic_launcher` and `ic_launcher_round`, referenced from the manifest. No PNG files.
- Timer ring: the arc moves linearly between ticks toward the value expected at the next tick, while counting down (asserted by unit and Compose tests, not visually reviewed), and snaps when the session changes. With `reduceMotion` it shows each tick as a step.
- Controls: filled button for the main action, outlined for secondary, error colored filled button for Discard session in the dialog, text button for the safe choice. Minimum 48dp touch targets (56dp high for the main action). Length choices are a custom chip with the radio button role, a state description, and a check mark plus fill plus bold label for selection. Spacing comes from the internal `FocusSpacing` object.
- Completion animation (covered by tests and a CI recording, not visually reviewed): a sprout grows and the ring fills once per completion id. The last celebrated id is saved with `rememberSaveable`. It plays only when the composition watched a session run, so recreation and process restore show the finished state. With `reduceMotion` it shows the finished state at once.
- Accessibility: ring `contentDescription` in words ("12 minutes 34 seconds remaining" when not counting down, whole minutes while running so it changes once a minute, "Session complete" at the end), headings on the title and dialog title, one live region status line chosen by `liveStatusOf`, labelled dialog buttons.
- Font scale: presets and controls wrap (`FlowRow`), both layouts scroll, the dialog text scrolls, the digits grow with the font scale as far as they fit in the ring.
- `:core:designsystem` stays deferred (ADR updated). `FocusUiState` gained `completionId`, set by `FocusViewModel` from the unacknowledged completion. No domain or data behavior changed.

## Contrast pairs (computed)

After the CI run the dialog pairs were added to `ContrastTest` (primary and error text on the dialog surface, and the Discard session button color against it, in both schemes). They were checked by hand arithmetic only and have not been run in CI yet. The pairs below were computed with a throwaway script while choosing the colors, and are asserted by `ContrastTest` in CI. Text pairs need 4.5 to 1, graphics 3 to 1. In both light and dark schemes: onPrimary on primary, onPrimaryContainer on primaryContainer, onSecondary on secondary, onSecondaryContainer on secondaryContainer, onTertiary on tertiary, onTertiaryContainer on tertiaryContainer, onError on error, onErrorContainer on errorContainer, onBackground on background, onSurface on surface, onSurfaceVariant on surfaceVariant and on surface, error and primary text on surface, onSurface and onSurfaceVariant on the dialog surface (surfaceContainerHigh), inverseOnSurface on inverseSurface. Graphics: outline on surface, primary and tertiary on the ring track, primary on surface (selected chip border). The script printed OK for all 38 pairs it covered (a subset of the test) with no failures. The exact ratios are printed by the unit test only when it fails, so the numbers are not recorded here.

## Files changed

- `:app` main: `ui/theme/{Color,Theme,Type,Shape}.kt`, `res/values/{colors,themes}.xml`, `res/values-night/{colors,themes}.xml`, `res/drawable/ic_launcher_{foreground,monochrome}.xml`, `res/mipmap-anydpi-v26/ic_launcher{,_round}.xml`, `AndroidManifest.xml`, `build.gradle.kts` (adds `implementation(libs.androidx.compose.foundation)`, and `testImplementation(libs.junit)`).
- `:app` tests: `src/test/.../ui/theme/{ContrastTest,ThemeResourcesTest}.kt`. `src/androidTest/.../{FocusScreenTestHost,FocusScreenLayoutTest,FocusScreenAccessibilityTest,FocusScreenMotionTest,ThemeSchemeTest}.kt`.
- `:feature:focus` main: `FocusScreen`, `TimerRing`, `FocusControls`, `CompletionCelebration`, `FocusSemantics`, `FocusSpacing`, `LiveStatus`, `ReducedMotion`, `RingMotion`, `SpokenTime`, `FocusUiState`, `FocusViewModel` (one line: `completionId`), `FocusTestTags` (additions only), `res/values/strings.xml`.
- `:feature:focus` tests: `src/test/.../{SpokenTimeTest,RingMotionTest,ReducedMotionTest,CelebrationRulesTest,LiveStatusTest}.kt`.
- Docs: `README.md`, `CLAUDE.md`, `CONTRIBUTING.md`, `docs/architecture/001-architecture-decision.md`, `docs/verification/README.md`, this record.
- Dependencies: `gradle/libs.versions.toml` gains the catalog entries `androidx-compose-runtime-saveable`, `androidx-compose-animation-core` and `androidx-compose-foundation`. `feature/focus/build.gradle.kts` declares them. `app/build.gradle.kts` adds foundation and junit.
- CI and scripts: `.github/scripts/capture-screens.sh` (new) and a `visual-evidence` job in `.github/workflows/android-ci.yml`. They are part of the branch diff and are listed here for completeness.
- Review round after run 47803806371, recorded by run 47822356282 at head b9abe52: `RingMotionTest` (tick interval check), `ContrastTest` (dialog pairs), a comment in `CompletionCelebration`, wording in `README.md`, `CLAUDE.md`, `CONTRIBUTING.md`, the ADR and `docs/verification/README.md`, and capture-script fixes already in b9abe52. The later capture-script change in this commit (app ANR or crash dialog) is not covered by that run.

## Verification

Local Gradle, emulator and adb: not run on the machine that wrote the change. Reason: this machine is shared and builds are not allowed in this window. All results below come from GitHub Actions run 47822356282 at head b9abe52, which includes the review-round changes after 3a6831f. The capture-script change in this commit is not part of that run.

| Check | Command | Result |
|---|---|---|
| Architecture check self test | `.github/scripts/test-check-architecture.sh` | build job: success |
| Architecture boundaries | `.github/scripts/check-architecture.sh` | build job: success |
| JVM unit tests | `./gradlew :core:domain:test testDebugUnitTest` | 180 of 180 passed: ContrastTest 4, ThemeResourcesTest 2, FocusViewModelTest 46, ReducedMotionTest 2, LiveStatusTest 4, SpokenTimeTest 7, RingMotionTest 7, CelebrationRulesTest 4, FocusRulesTest 21, RestoreTimingTest 13, ActiveSessionTest 3, FocusPresetTest 2, InMemoryFocusSessionRepositoryTest 42, InMemoryContractTest 23 |
| Room schema check | CI step "Check exported Room schema is committed" | success (no schema change in this PR) |
| Lint, no baseline | `./gradlew lintDebug` | success |
| Debug build | `./gradlew :app:assembleDebug` | success |
| Launch smoke | scripts in `.github/scripts` | emulator-launch job: success |
| Process death smoke, strict and force-stop scenarios | scripts in `.github/scripts` | emulator-launch job: success |
| Instrumented tests | `./gradlew --continue :app:connectedDebugAndroidTest :core:data:connectedDebugAndroidTest` | 119 of 119 passed. `:app` 36: FocusScreenLayoutTest 14, FocusScreenAccessibilityTest 12, FocusScreenMotionTest 6, CancelConfirmationTest 1, LaunchSmokeTest 1, RotationTest 1, ThemeSchemeTest 1. `:core:data` 83 |
| Screenshots and recordings | `visual-evidence` job | job: success. Screenshots for light, dark, 200% font and 200% font landscape, and two completed session recordings per label (animations on and reduced motion), uploaded as the artifact `focus-garden-visual-evidence`. In both the before and after captures every screenshot configuration was ok (portrait 1080x2400, landscape 2400x1080) and both recordings detected the completed state |
| Physical device | none | NOT RUN. No physical device |
| TalkBack | none | NOT RUN. Nobody listened to the screen with TalkBack. Only semantics are asserted in Compose tests |
| 200% font scale on a real device | none | NOT RUN. Only emulator Compose tests with a forced font scale and emulator screenshots |
| Wider API matrix | none | NOT RUN. Only API 34 |
| Real reboot | none | NOT RUN, unchanged from FG-03 |
| N08 device matrix | none | NOT RUN. Still the gate before `main` |
| Changes after run 47803806371 | the review round files above, plus capture-script fixes already in b9abe52 | recorded by run 47822356282 at head b9abe52: build, emulator-launch and visual-evidence all success. The capture-script change in this commit is not part of that run |

### CI history

- Run 47797592731: failed to compile (missing saveable dependency).
- Run 47798375423: failed (wrong `rememberSaveable` import).
- Run 47799217555: the emulator job failed to compile the accessibility test (`SemanticsActions.OnClick`).
- Run 47802057586: one layout test failed (it clicked a control outside the viewport). The test was fixed with `performScrollTo`.
- Run 47803806371: green.
- Run 47822356282 at head b9abe52: green (build, emulator-launch, visual-evidence). Visual evidence: before and after each produced 8 screenshots (light, dark, 200% font and 200% font landscape, all orientation checks ok) and two completed session recordings (animations on and reduced motion), both with the completed state detected.

### Visual evidence limits

Run 47822356282 records two completed session videos per label: one with animations on and one with reduced motion. Screenshots are still taken with animations off. The emulator-launch job still runs with animations switched off. The smoothness of the ring and the sprout were not judged visually by anyone. The recordings are evidence for a human to look at. "Smooth countdown visual" stays logic verified by unit and Compose tests, not visually reviewed.

## Boundary findings

Pre-implementation (agent, read-only): no rule violated. It advised that the play-once state is better held in the ViewModel or `FocusRoute`. This change keeps it in the composition, as the task required (`rememberSaveable`, keyed on the completion id), because it is state of the animation only, reads no clock and changes nothing in the domain. This is recorded in the ADR. The agent also advised updating the ADR first, noting that CI emulators run with animations disabled, and documenting the public test keys. All three were done.

Post-implementation (agent, read-only): no boundary violation, test tags and texts relied on by the smoke scripts kept. It found a duplicated "Paused" label, a paused ring that could lead the digits by one tick, timer digits that could touch the ring stroke in a short landscape window, and an unused import. All four were fixed. Findings it left open: ring and time text are read separately by a screen reader (the time text must stay visible to the smoke script), and the portrait test window needs an emulator at least 640dp tall.

## Manual interventions

None. No local build was possible. The maintainer commits and pushes.

## Skipped review items

- Ring progress semantics key is read inside the `semantics` block. It is a test hook, documented in the ADR, with no behavior impact for users. Making the read lazy could not be checked here because tests cannot be run in this window, so it was not changed.
- Ring description and digits are read as two stops by design (documented). Left open.

## Known limitations

- Animation behavior is asserted with the Compose test clock and counters. The emulator-launch job and the screenshot path run with animations switched off (animator scale 0), which the Compose test environment may or may not honor, so the tests do not assert partial progress of a tween. The visual-evidence job records one completed session with animations on and one with reduced motion. Whether the animations look smooth was not seen by anyone.
- The two public semantics keys exist for tests.
- The celebration plays again if the user keeps the screen open and a background expiry is reconciled when the app returns to the foreground in the same process, because the screen watched the session run. After process death it does not play.
- The N08 device matrix is still the gate before `main`.

## Verdict
CI PASS for run 47822356282 at head b9abe52 (includes the review-round changes). The capture-script change in this commit is not part of that run. Physical device, TalkBack and the wider API matrix: NOT RUN.
Approved by:
