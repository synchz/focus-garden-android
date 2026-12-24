# FG-14: README, documentation and CI screenshot showcase

Date: 2026-12-24
App commit: branch `feat/fg-14-readme-docs-showcase`, based on `beta` at 547ec88. The results below are for the tree committed in this PR.
Toolkit commit: clone at 6126e977a1af71caa24653e8ae47a6ba87b6224d (plugin `agent-toolkit-for-android`, version 0.2.0-rc.1). `android-agent-toolkit:android-select-architecture` loaded from a second clone, the 527d975 pin (see Known limitations).
Claude Code version: not recorded (the `claude` CLI was not on PATH in the session).
Claude model: claude-opus-5-5

No Kotlin source, resource, build file, CI workflow or schema changed. The PR changes Markdown and adds the CI screenshots, which are binary files. That is why it has a record.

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

## Screenshot source

- Artifact `focus-garden-screenshots` (id 17716775622) of Android CI run 51458107707, PR #21 (FG-13), head fcaf546. The run built the merge revision 4f5cbe8. All jobs passed: `build`, `emulator-launch`, `visual-evidence`.
- Command: `gh run download 51458107707 -R synchz/focus-garden-android -n focus-garden-screenshots -D <empty staging dir>`, exit 0. Files were then copied unchanged. The two instrumentation logs were left out; both read `OK (2 tests)`.
- PR #21 compared with `beta`: two commits, which add only `DemoScreenshotTest`, the capture script and its self test, the CI step and docs. So the screens show the `beta` app.
- Manifest: API 34 `sdk_gphone64_x86_64`, en-US, animation scales 0, frame 400 x 800 dp, font scale 1. Seeded with 15 sessions over 10 days, today 2026-12-21 (UTC). The repeat run produced byte-identical files. `RESULT: OK`.

| Command | Exit | Result |
|---|---|---|
| `cd docs/screenshots && grep -E '\.png' manifest.txt \| awk '{print $7"  "$2}' \| sha256sum -c -` | 0 | 8 of 8 `OK` |
| `file docs/screenshots/*.png` | 0 | 8 PNGs, 1050 x 2100, RGBA |

## CI evidence cited by the docs

These come from GitHub Actions and were read with `gh run view`. They were not run in this session.

- Run 51468298309 (push to `beta`, 547ec88), success:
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
  - That `DemoScreenshotTest` is in PR #21, not on `beta`, and "(UTC)".
  - The five excluded backup domains.
  - Nits: version file locations, "Unknown date", "compiler-enforced" and "after an update".
- Not applied: the CI facts bullet in CLAUDE.md leaves out `visual-evidence`. This text was not changed in this PR.

## Manual interventions

- `JAVA_HOME` set by hand to the installed JDK 17. `java` is not on PATH.
- The two read-only critics ran in parallel. I applied their findings, then re-checked the changed sentences against the source files.

## Known limitations

- The docs describe `beta`. FG-09 to FG-13 (PRs #17 to #21) are open and not described.
- Two toolkit clones were loaded: 6126e97 and the 527d975 pin. CLAUDE.md names the `android-agent-toolkit:` plugin, so `android-select-architecture` ran from 527d975. The pin in CLAUDE.md was not moved.
- Found in the Garden screenshot, not fixed: the summary reads "In view: 3 sprouts,7 saplings,5 mature trees". There is no space after the commas. `feature/garden/src/main/res/values/strings.xml:24` (`<string name="garden_summary_separator">, </string>`) loses its trailing space, because Android resource compilation trims unquoted whitespace. Fixing it is a code change for a later step, for example `" "` escaping or a quoted value with a test.
- The emulator gate has not run on API 26 and 36 since FG-06.

## Verdict

PASS for the architecture check, unit tests and debug lint on the workstation, and for the screenshot checksums. NOT RUN for instrumented tests, the emulator gate and device checks in this session.
Approved by: pending maintainer review
