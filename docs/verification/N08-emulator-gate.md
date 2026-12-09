# N08: Emulator gate on API 26 and API 36
Date: 2026-12-07
App commit: branch `feature/n08-emulator-gate`, cut from `beta` at 5bf432f. The runs below are at head 875ce00.

This record covers emulator testing only. No physical device was used and nothing here claims a physical device result. The separate phone checklist is [real-device-check.md](real-device-check.md) and it is not run.

## What was added

- Workflow `.github/workflows/emulator-gate.yml`: a matrix over API 26 and API 36 on `ubuntu-latest` with KVM and `reactivecircus/android-emulator-runner`, image `google_apis` x86_64, profile `pixel_6`, cold boot (`-no-snapshot`). It runs on pull requests into `develop` and `main`, on pull requests into `beta` that change the gate files, and by hand.
- `.github/scripts/emulator-gate.sh`: records the device properties, runs the launch smoke check, the full instrumented suites (`:app:connectedDebugAndroidTest` and `:core:data:connectedDebugAndroidTest`, which include the process restart and simulated reboot tests in `ProcessRestartTest`), then the scripted flow, and writes test counts and a summary.
- `.github/scripts/emulator-gate-flow.sh`: one scripted end to end flow through the UI, with a screenshot and UI dump per step.

## Flow stages (per API level)

- a: clear data, launch, start a 1 minute session.
- b: pause. c: resume.
- d: let the 1 minute session finish and check the completed message.
- e: start a 25 minute session, send the app to the background, kill the process, relaunch, check the session was restored in the same boot.
- f: `adb reboot`, wait for boot, relaunch. Checks: the boot completes, the session is not running, the one time notice is shown ("Your session was interrupted by a restart. It was not counted."), no completed message or celebration appears, the notice is gone after Dismiss, and it does not return after a relaunch.

The UI has no history screen yet, so "no credit" after the reboot is asserted in the flow only as "no completion shown". The credit rule itself is covered by the instrumented restart tests.

## Results

Run 47858098390 (attempt 2, all jobs green), https://github.com/synchz/focus-garden-android/actions/runs/47858098390

| | API 26 | API 36 |
|---|---|---|
| Emulator image | Android SDK built for x86_64, Android 8.0, `google_apis` x86_64 | sdk_gphone64_x86_64, Android 16, `google_apis` x86_64 |
| `:app` instrumented tests | 36 run, 0 failed | 36 run, 0 failed |
| `:core:data` instrumented tests | 83 run, 0 failed | 83 run, 0 failed |
| Total | 119 run, 0 failures, 0 errors, 0 skipped | 119 run, 0 failures, 0 errors, 0 skipped |
| Flow a to f (including kill and reboot) | PASS | PASS |
| Reboot check | boot count 2 after the reboot, session interrupted, notice shown once | boot count 2 after the reboot, session interrupted, notice shown once |
| Artifacts | `emulator-gate-api-26` | `emulator-gate-api-36` |

Attempt history, stated as it happened:

- Run 47852214977 (head d14efcc): the flow failed at stage a on both levels because the instrumented run uninstalls the app, and the launch smoke check failed on API 26 because `adb logcat -c` returned an error there. Both were script bugs and were fixed.
- Run 47855021622 (head a48f013): the flow failed at stage a on both levels because the idle screen legitimately shows the preset time. Assertion fixed.
- Run 47858098390 (head 875ce00), attempt 1: API 26 passed. API 36 had one instrumented failure, `RotationTest.sessionAndControlsSurviveRotationAndRecreation` ("No compose hierarchies found in the app" after recreate), with the flow passing. The same test passed on API 36 in the earlier run and in attempt 2. Treat it as an intermittent failure on API 36, not yet explained, and watch for it.

## Not covered

- No physical device. No TalkBack run. The reboot is an emulator reboot (`adb reboot`).
- The emulator gate is a gate before main alongside the phone checklist. It does not replace it.

## Verdict
PASS on API 26 and API 36 for run 47858098390 attempt 2, with the intermittent API 36 rotation test failure noted above.
Approved by:
