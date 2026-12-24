# FG-09 post-merge follow-up: fail-closed focus reads in the capture script, documentation and screenshots

Date: 2026-12-24
App commit: branch `docs/post-merge-followup`, from `beta` at a47447f (FG-09, PR #18, squash-merged). The results below are for the commits on this branch.
Toolkit commit: not used. No skill or agent was run for this change, and the toolkit clone was not touched.

## Capability invoked

None. This is a follow-up to the PR #18 review (capture script findings) and to the documentation items left open after PRs #17, #20, #21, #23 and #18 merged.

## Files changed

- `.github/scripts/capture-screens.sh` (the `visual-evidence` capture script):
  - New `read_focus`: reads the focused window with `dumpsys window` and keeps the exit status. The read is unavailable when dumpsys exits non-zero (including a timeout, 124, or 137 reported as 124, after the wrapper's one read-only retry) or prints no `mCurrentFocus` line. `fresh_app` now uses it for its read after a timed out `am start -W`, with unchanged behaviour and messages.
  - `recover_foreground` fails closed when that read is unavailable, in a round or after the last round. It sets `FOCUS_FAIL="focused window unreadable in recover_foreground (<cause>)"` and `FOCUS_UNREADABLE`, logs an ERROR and returns 1. It does not press BACK and does not start the activity. A successful read with `mCurrentFocus=null` is still an answer (no window has focus) and keeps the BACK and restart behaviour.
  - Diagnostics are collected once, by the existing caller paths (`config_failed`, `record_completed`, the final portrait wait). They name the reason as the failure reason. The configuration ends FAILED and a recording a WARNING, with the reason in the manifest.
  - `ensure_orientation` and `capture_config` stop at an unreadable focus, as they already did for an app fault. The orientation retries cannot press BACK or restart the activity after it.
  - The adb wrapper retry policy is unchanged. Only read-only calls are retried, and `input tap` and `input swipe` never are.
- `.github/scripts/test-capture-screens.sh`: new fake adb modes and scenarios (see Verification).
- `docs/screenshots/`: the eight PNGs and `manifest.txt` replaced from the `focus-garden-screenshots` artifact (id 17764497975) of Android CI run [51576487756](https://github.com/synchz/focus-garden-android/actions/runs/51576487756), the push to `beta` at a47447f. The instrumentation logs were not copied.
- `README.md`: screenshot source and alt text, the FG-09 features (tags, streaks, filters, Share summary), Room schema version 3, the verification summary for a47447f and the toolkit revisions line.
- `CLAUDE.md`: status paragraph for a47447f, CI results for FG-10, FG-09 and the `beta` pushes, the screenshot source, the toolkit revisions note and the preferences schema wording.
- Verification records:
  - FG-09: CI results of the final head 063a118, a table of the later PR #18 heads, and the merge.
  - FG-10: CI run 51471965463 and the toolkit revision note.
  - FG-11: the toolkit revision note.
  - FG-12: CI run 51487452892.
  - FG-13: CI runs 51475864120 and 51475864115.
  - FG-14: run 51531779302 result, the new screenshot source and stale "open PR" and "current head" statements.
  - This record, and its line in `docs/verification/README.md`.

## Verification

Run on the workstation. No emulator was used, by instruction.

| Check | Command | Exit code | Result |
|---|---|---|---|
| Script syntax | `for f in .github/scripts/*.sh; do bash -n "$f"; done` | 0 | 14 scripts, no syntax error |
| Capture script self test | `bash .github/scripts/test-capture-screens.sh` | 0 | "test-capture-screens: all scenarios passed", 57 `ok:` lines (the scenarios that existed before still pass, plus the new ones below) |
| Demo screenshot script self test | `bash .github/scripts/test-capture-demo-screenshots.sh` | 0 | "All capture-demo-screenshots.sh scenarios passed" |
| Architecture check self test | `bash .github/scripts/test-check-architecture.sh` | 0 | "PASS: all 37 cases met their expectation." |
| Release APK check self test | `bash .github/scripts/test-check-release-apk.sh` | 0 | "test-check-release-apk: 29 passed, 0 failed" |
| Process death smoke self test | `bash .github/scripts/test-process-death-smoke.sh` | 0 | "test-process-death-smoke: all cases passed" |
| Screenshot checksums | `cd docs/screenshots && grep -E '\.png' manifest.txt \| awk '{print $7"  "$2}' \| sha256sum -c -` | 0 | 8 of 8 `OK` |
| Screenshot format | `file docs/screenshots/*.png` | 0 | 8 PNGs, 1050 x 2100, RGBA |
| Copied files equal the CI artifact | `gh run download 51576487756 -n focus-garden-screenshots -D <empty dir>`, then `diff -r` against the staged copy | 0 | identical |

New self test scenarios (fake adb):

- `am-start-hang-once-focus-null` (review N07): after a timed out `am start -W`, `dumpsys window` prints `mCurrentFocus=null`. The run is ok, the NOTE "no focused window after the timed out am start -W (mCurrentFocus=null); no app dialog visible" is logged, and exactly one more start runs.
- `am-start-hang-dumpsys-hang-ignore-term`: after a timed out `am start -W`, `dumpsys window` ignores SIGTERM, so `timeout -k` ends it with exit 137 on both attempts (NOTE lines with exit 137). The read counts as unavailable after its retry. Every configuration is FAILED and every recording a WARNING with the unreadable focus reason. There is no recovery force-stop and no second start.
- `recover-dumpsys-fail`, `recover-dumpsys-hang` and `recover-dumpsys-empty`: the read in `recover_foreground` fails (exit 1), hangs past its retry (exit 124, retried once), or exits 0 with no `mCurrentFocus` line. Every configuration is FAILED and every recording a WARNING with "focused window unreadable in recover_foreground (...)". No BACK key event, `am start -n` or `am start -W` runs. Each configuration and recording has one diagnostics file naming the reason, and the manifest names it.
- `recover-launcher-1-dumpsys-fail` and `recover-launcher-3-dumpsys-fail`: the launcher is in focus for 1 or 3 reads, then the read fails. That covers the read in round 2 and the read after the last round. There are exactly 1 or 3 BACK presses and `am start -n` calls, none after the unreadable read, and the result is FAILED with the reason, not "app still not focused".
- `recover-dumpsys-hang-once`: the first read hangs once and its retry succeeds. The run is ok.
- `recover-focus-null-once`: `recover_foreground` reads `mCurrentFocus=null` once. It presses BACK once, restarts the activity, and the run is ok.

Negative check: on a copy of the script where both reads in `recover_foreground` fall back to the old behaviour (`read_focus || true`), the self test exits 1. All five new fail-closed scenarios fail: 21 BACK key events instead of 0, 1 or 3, and no FAILED reason.

CI results cited by the documentation were read with `gh run view` (jobs and conclusions), `gh run view --log` (test counts) and the JUnit XML of the `focus-garden-emulator-launch` artifacts of runs 51571410343 and 51576487756 (`:app` 146 test cases, 2 skipped, 0 failed; `:core:data` 96, 0 failed, in both).

Not run:

- The capture script on an emulator: no emulator by instruction. The `visual-evidence` job runs it on the pull request.
- `./gradlew` tasks: no Kotlin, resource or build file changed.
- The emulator gate: this branch changes no gate file.

## Review findings

None from a reviewer yet.

## Manual interventions

None.

## Known limitations

- The new fail-closed path is tested only with the fake adb. Whether a real emulator ever returns an unreadable focus at that point has not been seen in CI.
- `dismiss_system_dialog` still reads the focus after tapping "Close app" with the old tolerant read. An unavailable read there counts as "dialog gone", and the next `recover_foreground` round then fails closed on its own read.
- The emulator gate matrix (API 26, 34, 36) has not run since FG-06 (run 50745932073). Every PR #18 gate run passed only its `scope` job.

## Verdict

PASS for the script syntax, all five script self tests and the screenshot checksums on the workstation. NOT RUN for the capture script on an emulator (CI runs it on the pull request), the emulator gate and device checks.

Approved by: pending maintainer review
