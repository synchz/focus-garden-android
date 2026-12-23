# FG-13: CI emulator demo screenshots

Date: 2026-12-24
App commit: branch `feat/fg-13-ci-emulator-screenshots`, on `beta` at 8a7fd68. The results below are for the working tree committed in this PR.
Toolkit commit: 6126e97 (the loaded clone; CLAUDE.md still records 527d975, see Known limitations)
Claude Code version: not recorded (the `claude` binary is not on PATH in this session)
Claude model: claude-opus-5-5

## Capability invoked

- Skills: `agent-toolkit-for-android:compose-ui-testing-patterns`, `agent-toolkit-for-android:mobile-verification`, `agent-toolkit-for-android:ci-cd-and-automation`, `agent-toolkit-for-android:android-cli`, `agent-toolkit-for-android:ui-from-image`.
- Agents: `agent-toolkit-for-android:ui-test-writer` (sources of nondeterminism and the state checks to make before each capture), `agent-toolkit-for-android:test-engineer` (independent verification level and review).
- Toolkit CLI: `python3 -I -B <toolkit clone>/scripts/aat.py ui` and `... ui-test` (`aat` itself is not on PATH).

Highest evidence level reached: 4 (Android build verified) for the build, unit tests, lint and the androidTest compile. The capture itself has not run yet. In the toolkit's `mobile-verification` terms the screenshots are at the **structural** level until the `emulator-launch` job passes at this commit. No local emulator was run, as the story requires.

## Design summary

- `DemoScreenshotTest` (`app/src/androidTest`, new) works like `SeededNavigationTest`:
  - It runs the real `FocusGardenNavHost`, routes and ViewModels on an in-memory Room repository (`FocusRepositoryFactory.createInMemory`), with `FakeClock`, `FakeWallClock` and `FakeZoneProvider(UTC)`.
  - It seeds 15 completed sessions over 10 days through the repository contract, so the session ids, plants, dates and totals are the same on every run. Today is 2026-12-21; lifetime is 15 sessions and 7 h 50 min; the last 7 days hold 13 sessions and 6 h 35 min.
  - The frame is fixed at 400 x 800 dp with font scale 1, the window insets consumed, and `FocusGardenTheme(darkTheme = false | true)`. It is not a window, so the PNGs have no system bars.
- Before each capture the test asserts the state through semantics:
  - idle: `25:00`; no Loading, Error, Pause, completion or interruption notice;
  - Garden: `15 plants grown`; no Empty, older-hidden or unreadable notice;
  - History: `15`, `7 h 50 min` and the exact chart summary; no Empty or notices;
  - running: `17:42` after 7:18 on the fake clock, `Session running`, ring progress 438/1500, and still 15 sessions recorded.
- After each capture it checks:
  - the pixel size equals the frame (so a clipped capture fails);
  - the top-left pixel equals the scheme's surface color (so a wrong theme fails).
- It needs `animator_duration_scale` 0 (reduced motion: the ring, the plant sway and the bar growth do not animate) and the locale `en-US`, and fails otherwise.
- It runs only with the instrumentation argument `fgScreenshots=true`. Without it, both tests are skipped by an assumption. So `connectedDebugAndroidTest` on API 26, 34 and 36 is not slowed down, and does not uninstall the app (which deletes the files) before the script can pull them.
- It writes `focus-idle`, `focus-running`, `garden` and `history`, each `-light.png` and `-dark.png`, to the app's external files directory, `fg-screenshots/`.
- `.github/scripts/capture-demo-screenshots.sh` (new):
  1. Sets the three animation scales to 0.
  2. Installs the app and test APKs.
  3. Deletes the device folder and checks that it is gone.
  4. Runs the test with `am instrument` and requires `OK (2 tests)`.
  5. Pulls the eight files.
  6. Checks each file: the PNG signature, at least 4096 bytes, the same pixel size as the others, and a light file that differs from its dark pair.
  7. Runs the test a second time and compares every file byte for byte. A difference is a WARNING; with `STRICT_REPEAT=1` it fails.
  8. Writes `manifest.txt`: revision, device, locale, display, the animation scales read back, and per file the pixel size, bytes and SHA-256.

  Time bounds: every adb call has a timeout, one test run has 300 s and the whole script 720 s. A failed or timed-out run is followed by `am force-stop`. On failure, the logcat and a screenshot are kept. On exit, the test package and the app are uninstalled.
- `.github/scripts/test-capture-demo-screenshots.sh` (new) runs the script against a fake `adb` in 13 scenarios: ok, repeat off, repeat differs (warning, and failure with strict), failed run, skipped run, missing file, not a PNG, wrong size, too small, stale files that cannot be deleted, and light equal to dark.
- `.github/workflows/android-ci.yml`:
  - `build` job: runs the self test.
  - `emulator-launch` job: runs the capture first in the emulator script, so it happens even if a later smoke or test fails. A failure writes `screenshot-capture.failed`, and the last script line fails the step on it.
  - New steps, both `if: always()`: "Screenshot summary" (the manifest in the job summary, FAILED and WARNING lines as annotations) and "Upload demo screenshots" (the artifact `focus-garden-screenshots`, `screenshots/`, kept 14 days).

The screenshots are demo evidence for reviews, not reference images. Nothing compares them with a baseline. Nothing is committed as a baseline, and no baseline is created or approved.

## Files changed

- `app/src/androidTest/java/org/synchz/focusgarden/DemoScreenshotTest.kt` (new)
- `.github/scripts/capture-demo-screenshots.sh` (new), `.github/scripts/test-capture-demo-screenshots.sh` (new)
- `.github/workflows/android-ci.yml`
- `CLAUDE.md`, `docs/verification/README.md`, this record

No production code, build file, dependency or schema changed.

## Verification

Run on the workstation with `JAVA_HOME` set to JDK 17.0.21 and `sdk.dir` in the git-ignored `local.properties`.

| Check | Command | Exit code | Result |
|---|---|---|---|
| Script syntax | `bash -n .github/scripts/*.sh` | 0 | no output |
| Capture script self test (fake adb) | `.github/scripts/test-capture-demo-screenshots.sh` | 0 | `All capture-demo-screenshots.sh scenarios passed` (13 scenarios) |
| Architecture check | `./.github/scripts/check-architecture.sh` | 0 | `Architecture check passed.` |
| Unit tests, lint, androidTest compile | `./gradlew --no-daemon testDebugUnitTest lintDebug :app:compileDebugAndroidTestKotlin` | 0 | `BUILD SUCCESSFUL in 1m 15s`. The unit test tasks came `FROM-CACHE` because their inputs did not change. JUnit XML: 200 tests, 0 failures, 0 errors, 0 skipped. Lint: no errors. Every issue is in a category that was already there (`AndroidGradlePluginVersion`, `GradleDependency`, `NewerVersionAvailable`, `ObsoleteSdkInt`). `:app:compileDebugAndroidTestKotlin` executed and produced `DemoScreenshotTest.class` |
| androidTest compile after the last test edit | `./gradlew --no-daemon -q :app:compileDebugAndroidTestKotlin` | 0 | no output |
| Workflow YAML parses | `python3 -c "import yaml; yaml.safe_load(open('.github/workflows/android-ci.yml'))"` | 0 | parsed |
| Screen contract (existing screens, compose) | `aat.py ui --input <request>` (mode `existing_screen`, Focus, Garden, History, navigation host) | 0 | `ready`, U04, fidelity `existing-screen`, no Compose migration; `missingStates: ["offline"]` (the app has no network, so there is no offline state) |
| UI interaction gate | `aat.py ui-test --input <request>` (T05; the controls the test drives: three tabs, the 25 min chip, Start) | 1 | Fails as expected: both tests are `not_run`, so no interaction is observed. Device level `structural`. The output also prints the physical-device gap. The tool labels unobserved interactions `broken-state-transition`; they are unobserved, not broken |

Not run:

- `DemoScreenshotTest` and `capture-demo-screenshots.sh` on an emulator: no local emulator, by rule. The `emulator-launch` job runs them on API 34 in CI. Open questions that run settles:
  - Can `adb pull` read `/sdcard/Android/data/org.synchz.focusgarden/files` on the API 34 image? If not, the capture fails loudly.
  - Is a second run byte-identical?
- Visual review of the eight PNGs: there are none until CI runs.
- `.github/scripts/test-check-architecture.sh`: not run. No module or build file changed. CI runs it.
- `actionlint` and `shellcheck`: not installed.
- Physical device, TalkBack, 200% font scale: not done. These captures are at font scale 1 only.

## Review findings

- `ui-test-writer`: listed the sources of nondeterminism and the checks to make before each capture. Applied:
  - an exact `25:00` when idle;
  - ring progress, and the session count unchanged, when running;
  - the exact chart summary;
  - Loading, Error, Empty and notices absent on each screen;
  - insets consumed, the frame size checked, the corner pixel checked, and the locale checked.
- `test-engineer`: reported the level as structural until CI passes. Its findings:
  1. Stale files could be pulled if the delete failed and the tests were skipped. **Fixed**: the script fails unless the device folder is gone before each run, and the `stale` scenario covers it.
  2. A timed-out instrumentation could overlap the repeat run, and 900 s was long for the job. **Fixed**: `am force-stop` after a failed run, 300 s per run, 720 s in total.
  3. The corner pixel cannot detect a blank screen, because surface equals background. **Documented** in the test. The semantics checks cover a blank screen.
  4. The `adb pull` access and the locale extensions on API 34 can only be settled by CI. Either one fails loudly; neither can produce a wrong image.
- Self review: a byte-identical light and dark pair would have passed. The script now fails on it, and the `same-theme` scenario covers it. The seeded totals were recomputed (7 x 25 + 5 x 50 + 3 x 15 = 470 min). Today's 10:00 session is 50 min so that no total is a whole hour, whose formatting the test would otherwise have to guess.

## Manual interventions

None.

## Known limitations

- The capture adds two instrumented runs, about 1 to 3 minutes estimated, to `emulator-launch`, whose 45 minute limit is unchanged. Recent runs of the job took 8 to 11 minutes.
- The captures are of the 400 x 800 dp frame, not the whole device screen: no status bar, no system navigation bar.
- The toolkit clone loaded in this session is at 6126e97, not the 527d975 recorded in CLAUDE.md. Toolkit defects found during FG-13 were logged outside this repository.

## Verdict

NOT RUN for the emulator capture (it waits for CI). PASS for the local checks above.
Approved by:
