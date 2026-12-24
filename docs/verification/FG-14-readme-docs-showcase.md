# FG-14: README, documentation and CI screenshot showcase

Date: 2026-12-24
App commit: branch `feat/fg-14-readme-docs-showcase`, originally based on `beta` at 547ec88, later merged with `beta` up to 406fa62 (FG-13, FG-10 and FG-11) and then up to 8d969f8 (FG-12, #20). PR #23 merged into `beta` as 70b25f6, and FG-09 (#18) followed as a47447f. The results below are for the tree committed in this PR, except the screenshot source, which a post-merge follow-up replaced (see "Screenshot source").
Toolkit commit: clone at 6126e977a1af71caa24653e8ae47a6ba87b6224d (plugin `agent-toolkit-for-android`, version 0.2.0-rc.1). `android-agent-toolkit:android-select-architecture` loaded from a second clone, the 527d975 pin (see Known limitations).
Claude Code version: not recorded (the `claude` CLI was not on PATH in the session).
Claude model: claude-opus-5-5

The original FG-14 documentation and screenshot work changed Markdown and added binary screenshots. The PR #23 review follow-up additionally changed one Garden string resource and added or updated tests to prevent and verify the whitespace regression.

## Capability invoked

Discovery commands (plugin `agent-toolkit-for-android`, each runs `<toolkit clone>/scripts/aat.py`, exit 0):

- `/agent-toolkit-for-android:help`: help text for 0.2.0-rc.1.
- `/agent-toolkit-for-android:skills`: 47 skills.
- `/agent-toolkit-for-android:agents`: 17 agents.
- `/agent-toolkit-for-android:find "README documentation showcase verification status"`: `documentation-and-adrs` first, then `mobile-verification` and `test-engineer`.
- `/agent-toolkit-for-android:inspect`: `support: supported`, Gradle 8.13, AGP 8.11.1, Kotlin 2.2.21, all `supported`. It prints `modules: 9`, because it counts the root project and the `:core` and `:feature` parents. `settings.gradle.kts` includes six modules.

Skills, applied while writing the change:

- `android-inspect-project`: `aat.py inspect --root=<app repo> --format json`, exit 0. The profile is `supported`, has no findings, read 131 files, reached no limit and executed no build script. It confirms compile SDK 36, min SDK 26 and namespace `org.synchz.focusgarden`.
- `planning-and-task-breakdown`: story with criteria C1 to C9 and tasks T1 to T4 (kept outside the repository). `aat.py refine --root . --story <story>`, exit 0: `status ready`, 9 criteria, 4 tasks, order T1 T2 T3 T4.
- `documentation-and-adrs`: grounded claims, each checked against a file or a CI run. No decision changed, so no ADR was added or edited. `docs/architecture/README.md` only had a stale index, which this PR fixes.
- `orchestrate`: pattern `generator_critic` (I wrote the docs, two read-only critics reviewed them, at most 2 rounds). `aat.py pattern list`, exit 0.
- `fundamentals`: the manifests, components, backup rules and the runtime receiver checked against the README's offline section.
- `android-agent-toolkit:android-select-architecture` (527d975): run as a revisit of the existing structure. Outcome: keep the six-module decision of record 001. No module changed.

Agents (read only, findings below):

- `agent-toolkit-for-android:android-architect`: boundary claims in README. Verdict: needs changes.
- `agent-toolkit-for-android:android-reviewer`: every repository-verifiable claim in the changed docs. Verdict: changes_requested.

Highest evidence level reached: 4 (Android build verified) for the local checks below. The screenshots are emulator evidence from CI (API 34), not physical-device evidence.

## Files changed

- `README.md`: rewritten for the six-module app on `beta`. It covers the screens, the offline guarantees, the architecture with a diagram and the enforced rules, the commands, CI and the emulator gate, the verification status, and how the app is built with Claude Code and agent-toolkit-for-android.
- `CLAUDE.md`: current status and the CI runs on the `beta` head. It also covers the emulator gate status, the physical device wording, `docs/screenshots/`, the instrumented test list (`GardenScreenTest`), the Room rule wording, the toolkit note for FG-14 and the environment notes.
- `docs/verification/README.md`: six-module note. It adds the missing FG-01 and FG-02 records to the index, and this record.
- `docs/architecture/README.md`: index row for record 001, which already existed, plus its status.
- `docs/screenshots/`: eight PNGs and `manifest.txt` (new).
- PR #23 review follow-up: `CONTRIBUTING.md` (trailer rule), `feature/garden/src/main/res/values/strings.xml` (summary separator), `feature/garden/src/test/.../StringResourceWhitespaceTest.kt` (new) and `app/src/androidTest/.../GardenScreenTest.kt` (summary text assertion). See "PR #23 review follow-up" below.

## Screenshot source

- Current source (post-merge follow-up): artifact `focus-garden-screenshots` (id 17764497975) of Android CI run [51576487756](https://github.com/synchz/focus-garden-android/actions/runs/51576487756), the push to `beta` at a47447f after FG-09 (#18) merged. `build` and `emulator-launch` passed; `visual-evidence` is skipped on push events. The manifest reads revision a47447ff47c22b1d191fec69345d33b18a4a050f, the same device, locale, frame and seed as below, "repeat check: second run produced byte-identical files" and `RESULT: OK`. The eight PNGs and `manifest.txt` were copied unchanged (the instrumentation logs left out), and each PNG matches its SHA-256 in the manifest. The screens show the app after FG-09 to FG-14: the tag chips on Focus, the daily streak card and Share summary on History, and the Garden summary with the corrected ", " spacing ("In view: 3 sprouts, 7 saplings, 5 mature trees").
- Original source, kept as history: artifact `focus-garden-screenshots` (id 17716775622) of Android CI run 51458107707, PR #21 (FG-13), head fcaf546. The run built the merge revision 4f5cbe8. All jobs passed: `build`, `emulator-launch`, `visual-evidence`. The rest of this section describes that original copy.
- Command: `gh run download 51458107707 -R synchz/focus-garden-android -n focus-garden-screenshots -D <empty staging dir>`, exit 0. Files were then copied unchanged. The two instrumentation logs were left out; both read `OK (2 tests)`.
- PR #21 compared with `beta`: two commits, which add only `DemoScreenshotTest`, the capture script and its self test, the CI step and docs. So the screens show the `beta` app.
- Manifest: API 34 `sdk_gphone64_x86_64`, en-US, animation scales 0, frame 400 x 800 dp, font scale 1. Seeded with 15 sessions over 10 days, today 2026-12-21 (UTC). The repeat run produced byte-identical files. `RESULT: OK`.

| Command | Exit | Result |
|---|---|---|
| `cd docs/screenshots && grep -E '\.png' manifest.txt \| awk '{print $7"  "$2}' \| sha256sum -c -` | 0 | 8 of 8 `OK` |
| `file docs/screenshots/*.png` | 0 | 8 PNGs, 1050 x 2100, RGBA |

## CI evidence cited by the docs

These come from GitHub Actions and were read with `gh run view`. They were not run in this session.

- Run 51523463413 (Android CI, push to `beta`, 406fa62, after FG-13, FG-10 and FG-11 merged), success. Cited by README and CLAUDE.md after the `beta` merges:
  - `build`: `Architecture check passed.`, `check-release-apk: all checks passed`.
  - `emulator-launch` (API 34): JUnit XML of the `focus-garden-emulator-launch` artifact: `:app` tests="111" failures="0" errors="0" skipped="2" (the two `DemoScreenshotTest` cases, skipped without `fgScreenshots=true`; the Gradle log line reads `Finished 113 tests`), `:core:data` tests="85" failures="0" errors="0" skipped="0". `OK: release launch smoke passed`.
  - `visual-evidence`: skipped (pull requests only).
  - FG-11 tests in the same JUnit XML: `FocusPreferencesTest` 12 tests (`:app`) and `FocusPreferencesStorageTest` 2 tests (`:core:data`), 0 failures, 0 errors, 0 skipped. Cited by CLAUDE.md for the FG-11 instrumented tests.
- Run 51508968095 (Android CI, push to `beta`, 1b5d147, after FG-10 merged), success: `build` and `emulator-launch` success. JUnit XML of the `focus-garden-emulator-launch` artifact: `:app` tests="99" failures="0" errors="0" skipped="2", of which `AdaptiveNavigationTest` 11 tests, 0 failures, 0 skipped; `:core:data` tests="83" failures="0" errors="0". Cited by CLAUDE.md for the FG-10 Compose tests.
- Run [51531779302](https://github.com/synchz/focus-garden-android/actions/runs/51531779302) (Android CI, push to `beta`, 8d969f8, after FG-12 merged): completed, conclusion success. `build` and `emulator-launch` passed (`:core:data` "Finished 85 tests", `:app` "Finished 116 tests" with last progress line "(2 skipped) (0 failed)", "OK: release launch smoke passed"); `visual-evidence` skipped on push events. When this record was first written, `emulator-launch` was still in progress.
- Run 51468298309 (push to `beta`, 547ec88), success. Cited by the docs before the `beta` merges; kept as history:
  - `build`, including `check-release-apk: all checks passed`.
  - `emulator-launch` (API 34): `Finished 86 tests` (`:app`), `Finished 83 tests` (`:core:data`), `BUILD SUCCESSFUL`.
  - Release launch smoke: `OK: installed build is not debuggable`, Focus, Garden and History shown, no crash.
- Run 50745932073 (Emulator gate, PR #12 at its final head 6f0455d, FG-05/FG-06): `emulator-gate (26)`, `(34)` and `(36)` all success. The FG-06 record ends before this run. Its follow-up lists only the failed runs 50742727996 and 50742727939, so the passing run is recorded here. In the last 40 gate runs, the only later run that executed the matrix was 50782809794: API 26 and 36, on PR #14 into `main`. That PR is a CodeRabbit config commit on top of `main`, from before Garden and History, so it did not test `beta` code. FG-07 and FG-08 did not change the gate files, so on their PRs only the `scope` job ran.

## Verification

Run on the workstation with `JAVA_HOME` set to JDK 17.0.21 (Temurin, `java` was not on PATH) and the local Android SDK from `local.properties`.

| Command | Exit | Result |
|---|---|---|
| `./.github/scripts/check-architecture.sh` | 0 | `Architecture check passed.` |
| `./gradlew --no-daemon testDebugUnitTest lintDebug` | 0 | `BUILD SUCCESSFUL in 1m 33s`, 244 actionable tasks (126 executed, 118 from cache). Debug unit tests: 222, 0 failures, 0 errors, 0 skipped. Lint: 0 errors in every module, 18 warnings in `:app` (no change from `beta`, since no code changed) |
| `./gradlew --no-daemon :core:domain:test` | 0 | `BUILD SUCCESSFUL`, 95 tests, 0 failures (not part of the story's command; run because `testDebugUnitTest` does not include the JVM module) |

Test counts come from the JUnit XML files in `build/test-results`.

Not run:

- `./gradlew connectedDebugAndroidTest` and the emulator gate: no emulator in this session. CI runs `emulator-launch` on this PR.
- `lintRelease`, `assembleRelease` and `check-release-apk.sh`: not part of the story's checks. CI runs them.
- Physical device and TalkBack: not run.

## Review findings

`android-architect`:

- F1 (blocking): README said the script enforces all boundary rules, but record 001 says "bindings only in `:app`" is a convention. Fixed: README now names the five rules the script enforces and lists the binding and factory rule as a convention.
- F2: the classpaths of `:core:data` are not resolved. Fixed: README names the modules whose classpaths are resolved.
- F3: "persistence" was broader than the check. Fixed: "AndroidX (including Compose and Room), Hilt or Dagger".
- F4: the `internal` check matches only `class`, `interface` and `object`. Fixed in CLAUDE.md wording. Widening the pattern is a code change, left for a later step.
- F5: the test-fixture edges are not in the diagram. Fixed: a note under the rules.
- F6: the feature nodes did not say Hilt. Fixed.
- F7: not applied (table cell detail).
- F8: record 001 "Variant selected and why" still begins "Four modules". Not changed: an accepted record is not edited in substance, and the record's Decision section already explains the move to six.

`android-reviewer`:

- B1: the index linked this record before it existed. Fixed by this record.
- B2: the History receiver is unflagged below API 33. Fixed: README now states the API 33 and later flag, and that below it the receiver listens only for protected system broadcasts. It also says the androidx.core permission belongs to androidx.core's own helper. Whether the code should use `ContextCompat.registerReceiver` is a question for a later step.
- B3: README credited `aat inspect` and `aat refine` without a record. Fixed: it now cites this record for both, and FG-08 for `aat ui-test`.
- B4: the CLAUDE.md environment note said local builds started with FG-07. They started with FG-05. Fixed.
- Minor findings, fixed:
  - The source of the gate run (recorded here).
  - The origin of `GardenScreenTest` (PR #12, extended in FG-08).
  - The scope of "every PR carries a record".
  - Which stories used `6126e97`.
  - That `DemoScreenshotTest` was in PR #21, not yet on `beta`, and "(UTC)". PR #21 has since merged into `beta` (182ee65).
  - The five excluded backup domains.
  - Nits: version file locations, "Unknown date", "compiler-enforced" and "after an update".
- Not applied: the CI facts bullet in CLAUDE.md leaves out `visual-evidence`. This text was not changed in this PR.

## PR #23 review follow-up

- B01: README credited `aat ui-test` with gating the FG-08 Garden interactions. The FG-08 record shows exit 1, T05 failed and T07 a false success (a toolkit defect), with structural evidence only. Fixed: README now says aat ui-test was exercised and exposed verification gaps, that the Garden interactions were verified by the API 34 instrumented tests, and links the [FG-08 record](FG-08-garden-polish-a11y.md).
- N01: README now says a session that runs out in the background is reconciled when the app returns to the foreground. Checked against the code: `FocusRoute` calls `FocusViewModel.onForegrounded()` on `Lifecycle.Event.ON_START`, which calls `FocusSessionRepository.completeIfExpired()` (after `retry()` if storage had failed); the repository records it only if it is not already recorded.
- N02: "current `beta` head" became "verified `beta` revision".
- N03: not done in this PR. Done in the post-merge follow-up: `docs/screenshots/` now comes from Android CI run [51576487756](https://github.com/synchz/focus-garden-android/actions/runs/51576487756) on `beta` at a47447f, and the Garden screenshots show the summary with the ", " spacing.
- N04: fixed. `garden_summary_separator` is now the quoted value `", "`, which aapt2 keeps. There is only a default `values/strings.xml` in each module, so no translation had the same problem. Tests added: `StringResourceWhitespaceTest` (JVM, `:feature:garden`) fails on any unquoted string or plural item with leading or trailing whitespace and pins the separator; it failed with the old value (exit 1, both checks) and passes with the fix. `GardenScreenTest.populatedShowsPlantsAndOnlyPlantsAreTappable` now asserts the summary text ("In view: " and parts joined by ", "); it runs in CI only.
- N05: `CONTRIBUTING.md` now states the one exception to "no trailers": commits made with Claude Code end with `Co-Authored-By: Claude <noreply@anthropic.com>`, which commits in this repository carry.

- B02 (re-review of 79a50eb): README, CLAUDE.md and this record still called PR #21 open, named 547ec88 as the current `beta` head and described the navigation as a bar only. Fixed after checking `git log origin/beta` and `gh pr list`: FG-13 (#21), FG-10 (#17) and FG-11 (#19) are merged, and FG-09 (#18) and FG-12 (#20) were open at the time (both have since merged: FG-12 as 8d969f8, FG-09 as a47447f). README now describes the bar below 600 dp and the rail from 600 dp, and cites the `beta` push run 51523463413 for 406fa62 (see CI evidence). Screenshot evidence is tied to its revision (`beta` at a54c140 plus PR #21). Local checks after this change: `check-architecture.sh` exit 0 (`Architecture check passed.`), `./gradlew --no-daemon testDebugUnitTest lintDebug` exit 0 (`BUILD SUCCESSFUL in 13s`, 244 actionable tasks, 5 executed and 239 up to date, as no code changed; the debug unit test results for the current inputs: 306 tests, 0 failures, 0 errors, 0 skipped), `bash -n .github/scripts/*.sh` exit 0. Documentation only.

- B03 (review of 536b839): README said the app's own manifest requests no permission, but FG-11 added `android.permission.POST_NOTIFICATIONS` (`app/src/main/AndroidManifest.xml`). Fixed: README now names both permissions in the allowlist of `check-release-apk.sh` (`POST_NOTIFICATIONS` from the app's manifest, a runtime permission on Android 13 and later asked for only when the user turns the completion notification on, with in-app feedback if not granted; and the androidx.core `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`), and still says the check fails on any other permission. Checked against `NotificationOptIn.actionFor` (asks only when enabling, on API 33 and later, without the grant) and the permission result handler in `FocusRoute`. The Focus section now describes the FG-11 completion feedback preferences and the inexact deadline alarm, checked against `FocusPreferences`, `FocusScreen` (top bar button), `CompletionAlarmPlanner`, `CompletionAlarmCoordinator`, `CompletionAlarmHandler`, `CompletionNotifier` and `AndroidNotifications.kt`. CLAUDE.md now says the FG-10 and FG-11 instrumented tests ran in CI (runs 51508968095 and 51523463413, see CI evidence), and README, CLAUDE.md and this record no longer call FG-12 open or 406fa62 the current `beta` head. Local checks after this change: `check-architecture.sh` exit 0 (`Architecture check passed.`), `./gradlew --no-daemon testDebugUnitTest lintDebug` exit 0 (`BUILD SUCCESSFUL in 13s`, 244 actionable tasks, 5 executed and 239 up to date; debug unit test results for the current inputs: 320 tests, 0 failures, 0 errors, 0 skipped), `bash -n .github/scripts/*.sh` exit 0. Documentation only.

Local checks for the follow-up (JDK 17.0.21):

| Command | Exit | Result |
|---|---|---|
| `./.github/scripts/check-architecture.sh` | 0 | `Architecture check passed.` |
| `./gradlew --no-daemon testDebugUnitTest lintDebug :app:compileDebugAndroidTestKotlin :app:assembleDebug` | 0 | `BUILD SUCCESSFUL in 1m 4s`. Debug unit tests: 225, 0 failures, 0 errors, 0 skipped |

Not run locally: the instrumented tests (including the new `GardenScreenTest` assertion), as no emulator runs in this session. CI runs them on this PR.

## Manual interventions

- `JAVA_HOME` set by hand to the installed JDK 17. `java` is not on PATH.
- The two read-only critics ran in parallel. I applied their findings, then re-checked the changed sentences against the source files.

## Known limitations

- The docs describe `beta`. This record was written when the branch was based on `beta` at 547ec88, when FG-09 to FG-13 were open; this statement was updated after the `beta` merges. FG-13 (#21, 182ee65), FG-10 (#17, 1b5d147) and FG-11 (#19, 406fa62) are merged into `beta`, then FG-12 (#20, 8d969f8), this PR (#23, 70b25f6) and FG-09 (#18, a47447f). A post-merge follow-up updated README and CLAUDE.md for a47447f: their verification summary now cites the `beta` push run 51576487756, and the result of run 51531779302 for 8d969f8 is recorded above.
- Two toolkit clones were loaded: 6126e97 and the 527d975 pin. CLAUDE.md names the `android-agent-toolkit:` plugin, so `android-select-architecture` ran from 527d975. The pin in CLAUDE.md was not moved.
- The original Garden screenshot showed the summary as "In view: 3 sprouts,7 saplings,5 mature trees", with no space after the commas, because aapt2 trimmed the unquoted separator. Fixed in the PR #23 follow-up (N04). The post-merge follow-up replaced the screenshots from Android CI run 51576487756 (`beta` at a47447f), which show "In view: 3 sprouts, 7 saplings, 5 mature trees" (N03).
- The emulator gate has not run on API 26 and 36 since FG-06. FG-07, FG-08, FG-13, FG-10, FG-11, FG-12, FG-14 and FG-09 did not change the gate files.

## Verdict

PASS for the architecture check, unit tests and debug lint on the workstation, and for the screenshot checksums. NOT RUN for instrumented tests, the emulator gate and device checks in this session.
Approved by: pending maintainer review
