# FG-09 post-merge follow-up: fail-closed focus reads in the capture script, documentation and screenshots

Date: 2026-12-24
App commit: branch `docs/post-merge-followup` (PR #24), from `beta` at a47447f (FG-09, PR #18, squash-merged). The first part of this record covers the commits up to 39ac30c (39ac30c7610aa8c68c42a56d6ef6f63e3abcd557). The section "B01 fix" covers the commit after it, made for the PR #24 review.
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
  - B01 fix (commit after 39ac30c): `dismiss_system_dialog` reads the focus after tapping "Close app" with `read_focus` too. See "B01 fix" below.
- `.github/scripts/test-capture-screens.sh`: new fake adb modes and scenarios (see Verification and "B01 fix").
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

The checks in this section were run on the workstation on 39ac30c. No emulator was used, by instruction. The results for the B01 fix commit are in "B01 fix" below.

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

Not run on the workstation:

- The capture script on an emulator: no emulator by instruction. The `visual-evidence` job runs it on the pull request.
- `./gradlew` tasks: no Kotlin, resource or build file changed.

### CI on 39ac30c (PR #24)

Emulator runs in CI, read with `gh run view <id> --json jobs`:

| Workflow | Run | Head | Job | Result |
|---|---|---|---|---|
| Android CI | [51585561481](https://github.com/synchz/focus-garden-android/actions/runs/51585561481) | 39ac30c | `build` | success |
| Android CI | 51585561481 | 39ac30c | `emulator-launch` (API 34 emulator) | success |
| Android CI | 51585561481 | 39ac30c | `visual-evidence` (API 34 emulator, runs `capture-screens.sh`) | success |
| Emulator gate | [51585561321](https://github.com/synchz/focus-garden-android/actions/runs/51585561321) | 39ac30c | `scope` | success |
| Emulator gate | 51585561321 | 39ac30c | `emulator-gate` (API 26, 34, 36 matrix) | skipped |

Skipped in CI: the emulator gate's `scope` job passed, but its API 26, 34 and 36 matrix was skipped, because this branch changes no gate file and targets `beta`. A passed `scope` job is not a gate run: the gate matrix has not run on this branch.

## B01 fix

Review finding B01 (PR #24 review of 39ac30c): after tapping "Close app" (`aerr_close`) on another package's ANR or crash dialog, `dismiss_system_dialog` read the focus with `adb shell dumpsys window 2>/dev/null | grep mCurrentFocus || true`. When that read failed, timed out or printed no `mCurrentFocus` line, the empty result counted as "dialog dismissed", and `recover_foreground` then ran `am start -n` at once, before its own next read. So the app could be restarted while the focused window was unknown.

Change in `.github/scripts/capture-screens.sh`:

- `dismiss_system_dialog` reads the focus after the tap with `read_focus` and tells three outcomes apart:
  - Confirmed dismissed: the read works and shows no ANR or crash dialog. That includes `mCurrentFocus=null` (no window has focus). It returns 0, and `recover_foreground` starts the activity as before.
  - Confirmed still present: the read works and still shows the dialog. It force-stops the package the dialog names, as before, and returns 0.
  - Read unavailable (dumpsys exits non-zero, times out after its one read-only retry, or prints no `mCurrentFocus` line): it sets `FOCUS_FAIL="focused window unreadable after tapping Close app on a system dialog (<cause>)"`, where the cause is `FOCUS_CAUSE` from `read_focus`, for example `dumpsys window exit 1`. It also sets `FOCUS_UNREADABLE=1`, logs an ERROR and returns 1 at once. It does not force-stop the dialog's package.
- Callers:
  - `recover_foreground` already returned 1 on a failed `dismiss_system_dialog`, before its `am start -n`, both in its loop and after the last round. No activity start follows the unreadable read.
  - `fresh_app` (the read after a timed out `am start -W`) used to report every failed `dismiss_system_dialog` as the app's own ANR. It now checks `FOCUS_UNREADABLE` first. If it is set, fresh_app logs an ERROR and returns 1 without the recovery force-stop and without a second start, keeping `FOCUS_FAIL` as the reason.
  - The diagnostics are collected once, by the callers (`config_failed`, `record_completed`, the final portrait wait), and name `FOCUS_FAIL`. `ensure_orientation` and `capture_config` already stop at `FOCUS_UNREADABLE`.
- Unchanged: the app's own ANR or crash dialog (`APP_FAULT`) and the adb wrapper retry policy (read-only calls only; `input tap` and `input swipe` are never retried).

New fake adb scenarios in `.github/scripts/test-capture-screens.sh`. A System UI ANR dialog with a "Close app" button comes into focus, and `recover_foreground` taps it:

- `dialog-config-dumpsys-fail`, `dialog-config-dumpsys-hang`, `dialog-config-dumpsys-hang-ignore-term`, `dialog-config-dumpsys-blank` and `dialog-config-dumpsys-empty`:
  - Setup: the dialog comes up in every configuration, every recording and the final portrait wait.
  - The read after the tap does one of these: exits 1; hangs on both attempts (exit 124, retried once); ignores SIGTERM on both attempts (exit 137); prints nothing; or prints no `mCurrentFocus` line.
  - Asserted: every configuration is FAILED and every recording a WARNING, with the reason.
  - Asserted: no `am start`, BACK or System UI force-stop runs after the read, and the ERROR is logged.
  - Asserted: each of the 7 diagnostics files names the reason and is written exactly once, with none under a `fresh_app` or app fault name.
- `dialog-landscape-dumpsys-fail`, `-hang`, `-blank` and `-empty`:
  - Setup: the dialog comes up once, in `wait_orientation` during the first landscape attempt of `font2-landscape`.
  - Asserted: only `font2-landscape` is FAILED, with the reason, and the other configurations and the recordings are ok.
  - Asserted: no "landscape attempt N of 3 failed" NOTE: `ensure_orientation` stops at `FOCUS_UNREADABLE`.
  - Asserted: between the tap and the cleanup force-stop of the app, no `am start`, BACK, rotation call or System UI force-stop runs. Diagnostics are written once and name the reason.
- `dialog-start-dumpsys-fail`:
  - Setup: the first `am start -W` hangs with the dialog in focus. This is the `fresh_app` caller.
  - Asserted: `light` is FAILED with the reason, not as an app ANR, and there is no recovery force-stop, no second `am start -W` and no System UI force-stop. Diagnostics are written once.
  - Asserted: the other configurations are ok.
- `dialog-config-dismissed`: the tap closes the dialog. Every tap is followed by `am start -n`, there is no System UI force-stop, and the run is ok.
- `dialog-config-focus-null`: the read after the tap prints `mCurrentFocus=null`. It counts as dismissed, and the run is ok.
- `dialog-config-stays`: the dialog stays after the tap. System UI is force-stopped once per tap, as before, and the run is ok.

Results on the workstation, on the B01 fix working tree (on top of 39ac30c), with no emulator:

| Check | Command | Exit code | Result |
|---|---|---|---|
| Script syntax | `for f in .github/scripts/*.sh; do bash -n "$f"; done` | 0 | 14 scripts, no syntax error |
| Capture script self test | `bash .github/scripts/test-capture-screens.sh` | 0 | "test-capture-screens: all scenarios passed", 80 `ok:` lines (57 before; every earlier scenario still passes) |
| Demo screenshot script self test | `bash .github/scripts/test-capture-demo-screenshots.sh` | 0 | "All capture-demo-screenshots.sh scenarios passed" |
| Architecture check self test | `bash .github/scripts/test-check-architecture.sh` | 0 | "PASS: all 37 cases met their expectation." |
| Release APK check self test | `bash .github/scripts/test-check-release-apk.sh` | 0 | "test-check-release-apk: 29 passed, 0 failed" |
| Process death smoke self test | `bash .github/scripts/test-process-death-smoke.sh` | 0 | "test-process-death-smoke: all cases passed" |
| New tests against the 39ac30c script | the new `test-capture-screens.sh` in an empty temporary directory, next to `git show 39ac30c:.github/scripts/capture-screens.sh` | 1 | "55 failure(s)". All 10 unreadable scenarios fail: 5 `dialog-config-*`, 4 `dialog-landscape-*` and `dialog-start-dumpsys-fail`. The old script starts the activity after the unreadable read and reports the configurations ok. The dismissed, focus-null and stays scenarios, and every earlier scenario, pass on it. |

CI on the B01 fix commit: pending. Android CI and the emulator gate have not run on it yet, and no CI result is claimed for it here.

Not run: the capture script on an emulator (no emulator by instruction) and `./gradlew` tasks (no Kotlin, resource or build file changed).

## Review findings

PR #24 review of 39ac30c:

- B01 (blocking): fixed in the commit after 39ac30c, see "B01 fix".
- N01: no change. The flagged wording is a tooling false positive.
- N02: the emulator gate's `scope` job passed while its API 26/34/36 matrix was skipped. This is now stated in "CI on 39ac30c".
- N03: exact SHAs are kept. Workstation checks, CI emulator runs and skipped checks are in separate tables and lists.

## Manual interventions

None.

## Known limitations

- The new fail-closed path is tested only with the fake adb. Whether a real emulator ever returns an unreadable focus at that point has not been seen in CI.
- The fail-closed read after tapping "Close app" (B01) is also tested only with the fake adb. The fake dialog belongs to System UI; a launcher dialog takes the same code path, because only the package name differs.
- The emulator gate matrix (API 26, 34, 36) has not run since FG-06 (run 50745932073). Every PR #18 gate run, and PR #24 gate run 51585561321 on 39ac30c, passed only its `scope` job; the matrix was skipped.

## Verdict

Workstation: PASS for the script syntax, all five script self tests (on 39ac30c and on the B01 fix) and the screenshot checksums.

CI on 39ac30c: PASS for Android CI run 51585561481 (`build`, `emulator-launch`, `visual-evidence`). The emulator gate run 51585561321 passed only its `scope` job; the API 26/34/36 matrix was SKIPPED.

CI on the B01 fix commit: PENDING.

NOT RUN: the capture script on a local emulator, the emulator gate matrix and device checks.

Approved by: pending maintainer review
