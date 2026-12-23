# FG-12: Accessibility, localization and Compose drawing hardening

Date: 2026-12-24
App commit: branch `feat/fg-12-a11y-l10n-perf-hardening`, on top of `8a7fd68` (beta). The results below are for the change committed on that branch.
Toolkit commit: plugin `agent-toolkit-for-android` loaded from `<toolkit clone>` at `6126e977a1af71caa24653e8ae47a6ba87b6224d` (not edited). CLAUDE.md still records the earlier install at `527d975`.
Claude Code version: not recorded (the CLI does not report a version in this environment).
Claude model: claude-opus-5-5

## Capability invoked

- Skills: `localization-patterns`, `android-accessibility`, `jetpack-compose-performance`, `performance-optimization`, `mobile-memory`, `code-review-and-quality`, `deprecation-and-migration` (all `agent-toolkit-for-android:`).
- Agents: `agent-toolkit-for-android:mobile-performance-reviewer`, `agent-toolkit-for-android:android-reviewer`, `agent-toolkit-for-android:test-engineer`. Each read the change and reported. None of them edited files.

Highest evidence level reached: 4 (Android build verified): the architecture check, JVM unit tests, lint and compilation of the instrumented tests ran on the workstation (JDK 17.0.21, Android SDK 36). The instrumented tests were compiled but not run, because no emulator was allowed for this story. CI runs them on API 34. There was no physical device run, no TalkBack run and no performance measurement.

## Audit summary

### 1. Strings (`localization-patterns`)

All four modules (`:app`, `:feature:focus`, `:feature:garden`, `:feature:history`) were searched for literal UI text (`Text("`, `text = "`, `contentDescription = "`). None was found: FG-04 to FG-06 had already moved every visible string into module `strings.xml` resources with plurals. The only strings left in Kotlin are test tags, semantics keys, animation debug labels and preview data. What changed:

- Spoken words for abbreviated durations (accessibility content descriptions). The text on screen stays the same.
  - A Focus preset chip shows "25 min" and is read as "25 minutes". It reuses the `focus_spoken_minutes` plural. Changed in `FocusControls.kt` and `FocusScreen.kt`.
  - The History chart summary shows "1 h 15 min of focus…" and is read as "1 hour 15 minutes of focus…".
  - A History session row shows "50 min of focus" and is read as "50 minutes of focus". The row is a card with merged semantics, and TalkBack reads content descriptions instead of text, so the date line carries a description too. Without it, only the duration would be read.
- Translator comments on every placeholder string whose meaning is not obvious from its name: 4 in Focus, 3 in Garden and 4 in History. No string was renamed or removed.

### 2. Locale-aware formatting

- There was no `Locale.US` or other fixed locale in display code. Dates, times and day names already used `ofLocalizedDate`, `ofLocalizedTime` and `getDisplayName` with the configuration locale.
- Fixed: the History lifetime sessions count was displayed with `Int.toString()`, which ignores the locale's digits and grouping. It now uses `NumberFormat.getIntegerInstance(locale)`.
- The History formats moved into `HistoryFormats.kt` (internal), so they can be tested on the JVM.
- Counts inside string resources (`%d`) were already formatted by `Resources.getString` with the configuration locale.

### 3. Compose performance and memory (`jetpack-compose-performance`, `performance-optimization`)

Prerequisites: the code uses Kotlin 2.2.21 with the Compose compiler plugin, so strong skipping is on by default, and Compose BOM 2025.11.01. This project has no release variant with R8, no Baseline Profile and no Macrobenchmark module yet; release is not built. The fixes below come from reading the code. None was measured, so no speed gain is claimed.

| Category | Finding (before) | Fix | Metric it should move |
|---|---|---|---|
| 6 Graphics | `PlantArt.drawLeaf` allocated a `Path` for every leaf on every frame. Up to 28 plants sway in infinite transitions, which is up to about 200 `Path` objects per frame. | `Spacer` with `drawWithCache` and one cached `Path` per plant, rewound for each leaf. The blossom `listOf(...)` became a top-level array. | GC count and frame duration p95 on a 28-plant Garden |
| 6 Graphics | `TimerRing` built a new `Stroke` and arc geometry on every frame of the linear countdown animation. | Built in the `drawWithCache` cache block, which is rebuilt about once per tick, not per frame. | Frame duration p95 on the Focus screen while it runs |
| 6 Graphics | `Sprout` (the completion celebration) allocated two `Path` objects per frame. | Two cached paths, rewound each frame. | Allocations during the 900 ms celebration |
| 1 State / 4 Animation | `DayBar` read `animateDpAsState` in composition (`Modifier.height(height)`), so each of the 7 bars recomposed on every frame of the 400 ms animation. | The height is read in a `Modifier.layout` lambda (`animatedHeight`), so the bar is laid out again without recomposing. | Recomposition count of `DayBar` |

Scanned with no finding:

- Lazy layouts: every item has a stable key from the data, either the session id or a fixed string.
- Effects: `CalendarChangeEffect` unregisters its receiver in `onDispose`, and `rememberReduceMotion` holds no long-lived `Context`.
- Lifecycle: every route uses `collectAsStateWithLifecycle`, and the ViewModels use `WhileSubscribed(5000)`.
- Plant sway: the angle is read only while drawing.
- Custom modifiers: there is no `Modifier.composed`.
- Leaks: nothing holds an `Activity` beyond its composition.

Left as is, reported by `mobile-performance-reviewer`: `TimerRing` writes the test-only `FocusSemanticsKeys.RingProgress` from the animated value. With an accessibility service on, this invalidates semantics on every frame. It predates FG-12, and the FG-04 tests that assert linear ring motion depend on it. Changing it needs a decision on those tests, so it is a follow-up, not part of this change.

### 4. Lint (`code-review-and-quality`, `deprecation-and-migration`)

Baseline at `8a7fd68`: `./gradlew --no-daemon lintDebug` exited 0, with 0 errors and 18 warnings, all in `:app`. The other modules reported "No issues found".

- `ObsoleteSdkInt` (1 warning): `res/mipmap-anydpi-v26` is redundant with min SDK 26. Fixed by renaming the folder to `res/mipmap-anydpi`; the content is unchanged.
- `AndroidGradlePluginVersion`, `GradleDependency` and `NewerVersionAvailable` (17 warnings): these report newer versions of AGP, Gradle, Kotlin, KSP, Hilt, the Compose BOM, lifecycle, activity, coroutines and hilt-navigation.
  - Their result depends on what the Maven repositories publish on the day lint runs, not on the code.
  - Following them means several major migrations at once (AGP 8 to 9, Kotlin 2.2 to 2.5). That is against the staged, one major step at a time rule of `deprecation-and-migration`, and outside the scope of this story.
  - These three checks are disabled in `app/build.gradle.kts`, with the reason written next to them. Every other check stays at its default severity, and no lint baseline file was added.
  - Dependency upgrades remain a separate staged change.

### 5. Regression tests

- `feature/history/src/test/.../HistoryFormatsTest.kt` (new, 5 tests): the same values formatted in `Locale.US` and `Locale.GERMANY` (dates, 12 and 24 hour times, full spoken dates, short and one-letter day names, grouped counts), plus Arabic-Indic digits for `ar-EG-u-nu-arab`.
- `app/src/test/.../LocalizationPolicyTest.kt` (new, 8 tests): it scans the sources and resources of `:app` and the three feature modules. It fails on:
  - literal UI text;
  - a fixed `Locale` (a constant, a constructor or a language tag);
  - `toString()` used as display text;
  - a plural without an `other` item;
  - a string with several unnumbered placeholders;
  - a `Path()` created outside a `drawWithCache` cache block or a `remember`.

  One of the 8, `detectorsFindPlantedViolations`, plants one violation for each rule, so a detector that matches nothing fails. These are text checks on source files, not behavior checks.
- Instrumented (compiled, not run):
  - `HistoryScreenTest.abbreviatedDurationsAreSpokenInWholeWords`: checks the chart summary description, and the exact merged description of two session rows in order, date first and then duration. It builds the expected date and time with the device locale.
  - `FocusScreenAccessibilityTest.presetsAreRadioButtonsWithASelectedState`: now also asserts the description "25 minutes".

## Files changed

- Build: `app/build.gradle.kts` (lint block).
- `:app` resources: `res/mipmap-anydpi-v26/` renamed to `res/mipmap-anydpi/`.
- `:feature:focus`: `FocusControls.kt`, `FocusScreen.kt`, `TimerRing.kt`, `CompletionCelebration.kt`, `res/values/strings.xml`.
- `:feature:garden`: `PlantArt.kt`, `res/values/strings.xml`.
- `:feature:history`: `HistoryScreen.kt`, `HistoryFormats.kt` (new), `res/values/strings.xml`, `src/test/.../HistoryFormatsTest.kt` (new).
- `:app` tests: `src/test/.../LocalizationPolicyTest.kt` (new); `src/androidTest/.../HistoryScreenTest.kt`, `FocusScreenAccessibilityTest.kt`.
- Docs: `CLAUDE.md` (status, rules, launcher icon path), this record.

No Room schema change, no new dependency, no new module, and no permission change.

## Verification

Run on the workstation with `JAVA_HOME` set to JDK 17.0.21 and an Android SDK with platform 36.

| Check | Command | Exit code | Result |
|---|---|---|---|
| Architecture | `./.github/scripts/check-architecture.sh` | 0 | "Architecture check passed." |
| Unit tests, lint, instrumented test compile | `./gradlew --no-daemon testDebugUnitTest lintDebug :app:compileDebugAndroidTestKotlin` | 0 | BUILD SUCCESSFUL. testDebugUnitTest: 213 tests, 0 failures (`:app` 19, `:feature:focus` 70, `:feature:garden` 17, `:feature:history` 36, `:core:data` 71). Lint: "No issues found" in `:app`, `:feature:focus`, `:feature:garden`, `:feature:history` and `:core:data`. |
| Domain tests | `./gradlew --no-daemon -q :core:domain:test` | 0 | 78 tests, 0 failures |
| Lint baseline before the change | `./gradlew --no-daemon lintDebug` at `8a7fd68` | 0 | `:app`: 0 errors, 18 warnings (see section 4). Other modules: "No issues found". |
| Instrumented tests | `./gradlew connectedDebugAndroidTest` | not run | No emulator allowed in this story. CI `emulator-launch` (API 34) runs it. |
| Emulator gate | `.github/scripts/emulator-gate.sh` on API 26, 34 and 36 | not run | Runs only on PRs into `develop` and `main`. |
| Debug APK | `./gradlew :app:assembleDebug` | not run separately | CI `build` job. The resources and Kotlin of every module compiled in the run above. |
| Performance measurement | Macrobenchmark with `FrameTimingMetric`, `aat perf-record` and `aat perf-compare` | not run | No benchmark module, no release variant, no device; `aat` is not installed. |
| Visual comparison | screenshots or `aat visual-diff` for Garden plants, the timer ring, the sprout and the launcher icon | not run | No reference images exist in the project. `drawWithCache` with a rewound path should draw the same pixels, but that is not proven. |
| TalkBack, pseudolocales (`en-XA`, `ar-XB`), RTL, 200% font on a device | manual | not run | Needs a person with a device or an emulator. |

## Review findings

- `android-reviewer`: changes_requested, with one blocker: this record was missing. Now added. Other findings and what was done:
  - The merged row order was not asserted. Done: the test now checks the exact description list.
  - The lint block covers `:app` only. Its comment now says why: the version notices are reported against the catalog and wrapper, which only the `:app` report covers.
  - Gaps in the policy test regexes. They were widened to cover locale constructors and tags, `Text(x.toString())`, `%.1f`, and `Path()` in `Canvas`, `drawBehind` and `onDrawBehind` lambdas, each with a planted case.
- `mobile-performance-reviewer`: the fixes are correct. Reusing a rewound `Path` within one frame is safe, because RenderNode recording copies the path. Two items:
  - A misleading comment on the `TimerRing` cache, now corrected.
  - The semantics write on every frame, left as a follow-up (see section 3).
- `test-engineer`: the verification level is host JVM tests only. Findings and what was done:
  - The date in `HistoryScreenTest` depended on the locale. Fixed by building it with the device locale.
  - Only one session row path was checked. Fixed: the row with a date and time is now checked too.
  - The bar animation is never tested with motion on. Still open.
  - Every device, visual and manual check listed above is still required.

## CI follow-up: process death smoke on `fcc2272`

Run 51457344899, job `emulator-launch` 159013624064 (API 34), head `fcc2272`: `build`, unit tests and visual evidence passed; `.github/scripts/process-death-smoke.sh` (strict scenario) failed at step 1 with "FAIL: start button (focus_start) not found; are test tags exposed as resource ids?".

- Evidence (artifact `focus-garden-emulator-launch`): `ui-1-idle.xml` holds only a system dialog, "Pixel Launcher isn't responding" with `android:id/aerr_close` and `android:id/aerr_wait`. The failure screenshot shows the idle Focus screen (presets, 25:00, Start area) under that dialog. Logcat records the launcher's ANR (`dropbox:data_app_anr`) at 22:56:52, a few seconds after the app's cold start.
- Root cause: `uiautomator dump` captures only the focused window. The launcher's ANR dialog took focus, so the dump had none of the app's nodes. The app was not at fault: `MainActivity` still sets `testTagsAsResourceId` on the root that contains the Focus screen, and FG-12 did not change the Start button's tag, semantics or layout (no `clearAndSetSemantics` on the controls, no new first-launch screen).
- Fix: `process-death-smoke.sh` `dump_ui` now handles an ANR or crash dialog the way `emulator-gate-flow.sh` already does. A dialog of another package is saved (XML and screenshot), logged, closed with "Close app" and the dump is taken again, up to 3 times. A dialog of this app (package in `mCurrentFocus`, or a title starting with "Focus Garden") fails the check. Every restore assertion (running text, no Start control, cancel and pause shown, no resume, remaining time within wall time plus 5 s, strict kill without force-stop) is unchanged.
- Local checks: `bash -n .github/scripts/*.sh` exit 0. The new `dump_ui` was exercised offline with a stub `adb` that serves the real `ui-1-idle.xml` from the failed run: with the launcher as the dialog's package it closed the dialog and then found `focus_start`; with this app's package, or with a "Focus Garden isn't responding" title, it failed. The smoke itself needs an emulator and was not run locally; CI runs it on the next push.

## Manual interventions

None. The toolkit clone was not edited. Toolkit friction is logged outside the app repository.

## Known limitations

- No performance claim is backed by a measurement.
- The ring's test-only semantics key is still written on every frame.
- The policy test is a set of text heuristics, and code can get past them, for example a literal string on the line after `Text(`.
- English is still the only shipped locale. No `locales_config.xml` or per-app language setting was added, because there are no translations to list.

## Verdict

PASS at level 4 for the host checks above. NOT RUN for the instrumented tests, the emulator gate, visual comparison, performance measurement, TalkBack and the physical device.

Approved by: pending maintainer review.
