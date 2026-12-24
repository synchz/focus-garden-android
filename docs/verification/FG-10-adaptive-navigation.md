# FG-10: Adaptive navigation (bar or rail) and edge-to-edge insets

Date: 2026-12-24
App commit: branch `feat/fg-10-adaptive-navigation-form-factors`, based on `beta` at 8a7fd68. Results below are for the FG-10 commit on that base.
Toolkit commit: `<toolkit clone>` at 6126e977a1af71caa24653e8ae47a6ba87b6224d (CLAUDE.md records 527d975 as the installed revision and names 6126e97 as the clone later stories used; see Known limitations)
Claude Code version: not recorded (the `claude` CLI was not on the workstation PATH)
Claude model: claude-opus-5-5

## Capability invoked

- Skills (android-agent-toolkit, plugin `agent-toolkit-for-android`): `navigation`, `adaptive`, `platform`, `material3`, `android-ui-engineering`, `compose-ui-testing-patterns`. `platform` had nothing that applies (no OS integration, permission or manifest entry was added). `android-ui-engineering` asks for a ready screen contract; this is a change to the app shell's chrome, not a screen, so none was built.
- Agents:
  - `agent-toolkit-for-android:ui-test-writer` designed `AdaptiveNavigationTest`. Three of the API names it proposed do not exist in compose ui-test 1.9.5 and were corrected after the compile failed.
  - `device-form-factor-reviewer` (optional `pack-specialist-devices`, not enabled in this project) ran from its definition file through a read-only general-purpose agent. It was limited to large screens, foldables and edge-to-edge.
  - `agent-toolkit-for-android:android-reviewer` reviewed the diff. Its first verdict was `changes_requested`; the findings are below.

Highest evidence level reached: 4 (Android build verified). The build, JVM unit tests and lint ran on the workstation, and the instrumented tests compiled. No instrumented test ran: no emulator is allowed on the workstation, so CI runs them. No physical device, tablet, foldable or desktop window run was done.

## Design summary

- `TopLevelNavigationLayout` (new, `:app` `ui/navigation`): `BAR` or `RAIL` from width alone. `forWidth(width)` returns `RAIL` from 600 dp, the Material 3 compact to medium breakpoint, and `BAR` below it or when the width is unspecified. Never by device type.
- `FocusGardenNavHost` (`:app` `ui/navigation`):
  - The shell measures its own width with `BoxWithConstraints`. It fills the window, so this is the window width, also in multi-window and freeform windows, and tests can force a size.
  - Layout: `Row { [NavigationRail], Column { content, [NavigationBar] } }`. The content keeps its composition position when the chrome switches, so a resize across 600 dp keeps the shown screen, its saved state and the session ticker. `AdaptiveNavigationTest` checks this.
  - A `layout` parameter forces bar or rail. Only tests use it.
  - The rail items are centred, `selectableGroup`, 4 dp apart, and scroll in a short window.
  - No `NavigationSuiteScaffold`: no new dependency, the rule is a pure tested function, and the `nav_bar`, `nav_rail` and item tags stay stable for the gate scripts.
- Insets:
  - The bar pads system bars and display cutout on its bottom and sides. The rail pads them on its start, top and bottom.
  - The content area consumes only the side the chrome covers (bottom for the bar, start for the rail). Each screen keeps its `safeDrawingPadding` for every other side.
  - Before this change, the Scaffold's `consumeWindowInsets(innerPadding)` did the bottom part.
- `MainActivity`: `enableEdgeToEdge()` before `super.onCreate`, as before, on every API from 26. On API 29 and later `window.isNavigationBarContrastEnforced = false`, so three button navigation shows no translucent scrim over the bar. The icons still follow the theme. API 26 to 28 keep the scrim colour `enableEdgeToEdge` sets.
- State: the selected tab (`rememberSaveable`) and per tab state (`rememberSaveableStateHolder`) are unchanged. They sit above the chrome, so tab switches, rotation, recreation and bar or rail switches keep them. ViewModels are still scoped to the activity.
- No module, dependency, manifest, permission or schema change. The architecture check is unchanged.

## Files changed

- `:app` main:
  - `ui/navigation/FocusGardenNavHost.kt`
  - `ui/navigation/TopLevelDestination.kt` (`AppTestTags.NAV_RAIL`, `NAV_CONTENT`)
  - `ui/navigation/TopLevelNavigationLayout.kt` (new)
  - `MainActivity.kt`
- `:app` unit tests: `ui/navigation/TopLevelNavigationLayoutTest.kt` (new, 9 tests).
- `:app` instrumented tests:
  - `AdaptiveNavigationTest.kt` (new, 11 tests)
  - `BottomNavigationTest.kt`: the chrome check accepts the bar or the rail, so the test no longer depends on the window size; the first test is renamed `chromeShowsThreeDestinationsAndSwitchesBetweenThem`.
- Docs: `CLAUDE.md`, `docs/architecture/001-architecture-decision.md`, `docs/verification/README.md`, this record.

## Verification

Run on the workstation with `JAVA_HOME` set to JDK 17.0.21 and `sdk.dir` (in the git-ignored `local.properties`) set to an Android SDK with platform 36.

| Check | Command | Exit code | Result |
|---|---|---|---|
| Architecture check | `./.github/scripts/check-architecture.sh` | 0 | `Architecture check passed.` |
| Architecture check self test | `./.github/scripts/test-check-architecture.sh` | 0 | `PASS: all 37 cases met their expectation.` |
| Unit tests, lint, instrumented test compile | `./gradlew --no-daemon testDebugUnitTest lintDebug :app:compileDebugAndroidTestKotlin` | 0 | `BUILD SUCCESSFUL in 1m 22s` |
| Unit tests (from the JUnit XML reports of `testDebugUnitTest`) | part of the command above | 0 | 209 tests, 0 failures, 0 errors. `TopLevelNavigationLayoutTest`: 9 of 9 passed |
| Lint | part of the command above | 0 | `:app` has 18 warnings, 0 errors, all in categories already there (`AndroidGradlePluginVersion` 3, `GradleDependency` 6, `NewerVersionAvailable` 8, `ObsoleteSdkInt` 1). None come from the new code. The feature modules and `:core:data` have no warnings |

`:core:domain:test` is not part of the requested command and was not run for this record. `:core:domain` is unchanged.

`AdaptiveNavigationTest` covers:

- Bar at a 360 dp width and rail when forced. Each one is shown while the other is absent, its items are tabs with their label that are at least 48 dp both ways, every tab and both Start focusing callbacks are exercised, and the ticker starts once.
- Width decides the chrome end to end: `DeviceConfigurationOverride.ForcedSize` at 400 dp gives the bar and at 840 dp the rail. The resize keeps the tab, its saved count and the ticker.
- A runtime bar and rail switch keeps the tab and per tab state, and the tab is not recreated.
- `StateRestorationTester` recreation keeps the tab and per tab state, with the bar and with the rail.
- Back from Garden and History returns to Focus with the rail.
- In a 160 dp tall window the rail scrolls, so History stays reachable.
- Edge to edge with the bar: the screen pads the status bar, the bottom padding is 0, and the bar reaches the window bottom and is at least the inset plus 48 dp tall.
- Edge to edge with the rail: the screen pads top and bottom by the window insets and 0 at the start, and the rail reaches the start, top and bottom edges.
- With a right to left layout the rail sits at the right of the content.
- Every test checks that the content never overlaps the chrome.

Not run:

- `./gradlew connectedDebugAndroidTest`, including `AdaptiveNavigationTest`, the changed `BottomNavigationTest` and the existing instrumented tests. The workstation must not run emulators. CI runs them on API 34, and the emulator gate on API 26, 34 and 36 for PRs into `develop` and `main`.
- `aat ui-test`: there are no observed results to submit until the instrumented tests run.
- Tablet, foldable (folded, unfolded, tabletop), split screen and freeform resize, phone landscape on a device, three button navigation on API 26 to 28 and 29+, display cutout in landscape, 200% font scale, TalkBack: not done.
- Visual review of the rail: no screenshot.

## Review findings

- `device-form-factor-reviewer` (via its definition): no blocker.
  - Major: foldable posture is not handled. Recorded below as out of scope.
  - Minor, fixed: the rail did not scroll in a short window.
  - Minor, fixed: `BottomNavigationTest` assumed a bar.
  - Minor, recorded below: rail labels at 200% font; the Garden and History lists end above the bottom system bar in rail mode instead of scrolling behind it.
  - Nit, not done: no keyboard shortcuts.
- `android-reviewer`, first verdict `changes_requested`:
  - Major, fixed: no verification record (this one).
  - Major, fixed: inset consumption had no test. Added the two edge-to-edge tests and the right to left test.
  - Minor, fixed: the rail's inner scrolling column needed `selectableGroup`.
  - Minor, fixed: the 4 dp item spacing was lost.
  - Nits, fixed: test rename and comment wrap.
  - It confirmed that the content keeps its identity across the bar and rail switch, and that the inset consumption is right in right to left layouts.
  - Not re-reviewed after the fixes.
- `ui-test-writer`: the proposal did not compile (`assertTouchWidthIsAtLeast`, `assertTouchHeightIsAtLeast`, `emulateSaveAndRestore`). Replaced with `assertWidthIsAtLeast`, `assertHeightIsAtLeast` and `emulateSavedInstanceStateRestore`. A fragile `hasEnabledCallbacks()` assertion was dropped.
- Self review: two `testTag` modifiers on one layout node in the fake tab would merge into one semantics node, so the tab was split into separate nodes.

## Manual interventions

None.

## Known limitations

- Foldable posture (`FoldingFeature`, tabletop and book) is out of scope for FG-10. There is no `androidx.window` dependency. In tabletop posture the Focus ring can sit across the hinge. Revisit with a list-detail or two pane layout.
- The rule is width only. A wide but very short window gets the rail, whose items scroll. There is no compact height rule.
- Rail labels are one line with an ellipsis, so a long label may be cut at 200% font scale. The accessible name stays whole.
- In rail mode the Garden grid and History list stop above the bottom system bar (outer `safeDrawingPadding`) instead of scrolling behind it with `contentPadding`. A change to the screens touches the repeated helpers and is left for the `:core:designsystem` step.
- The start edge test only shows that the start padding is 0. On a phone in portrait the start inset is 0 anyway, so consuming the start side is only exercised in landscape or with a cutout on the start edge.
- The toolkit clone the skills loaded from (6126e97) is newer than the install revision CLAUDE.md records (527d975). This is recorded, not an open question: CLAUDE.md ("Android toolkit assets") and README ("Toolkit revisions") name both revisions and which stories used the 6126e97 clone. The install pin stays at 527d975; moving it is a maintainer step.

## Verdict

- PASS: architecture checks, unit tests, lint and instrumented test compilation on the workstation.
- PASS in CI on the final PR #17 head 7193d47: Android CI run [51471965463](https://github.com/synchz/focus-garden-android/actions/runs/51471965463), jobs `build`, `emulator-launch` and `visual-evidence` passed. The `emulator-launch` log (API 34) shows `:core:data` "Finished 83 tests" and `:app` "Finished 97 tests" (last progress line "(0 skipped) (0 failed)"), and "OK: release launch smoke passed". After the merge, the `beta` push run 51508968095 (1b5d147) ran `AdaptiveNavigationTest` (11 tests, 0 failures).
- NOT RUN: the emulator gate matrix (API 26, 34, 36) and device checks (no tablet, foldable or desktop window run).

Approved by:
