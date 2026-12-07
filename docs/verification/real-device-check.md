# Real device check

Goal: prove the debug APK works on one physical phone. Run it before `develop` is merged into `main`. It covers the Focus screen and the saved session behavior, which is everything on `beta` so far. Garden and History screens do not exist yet, so they are not checked. Takes about 30 minutes.

## What you need
- One Android phone on Android 8.0 (API 26) or newer, USB debugging on.
- A computer with `adb` (Android platform-tools) and the GitHub CLI signed in with read access to synchz/focus-garden-android.

## Steps
1. Download the APK built by CI for the commit under test (run id: "Android CI" check on the PR):
   `gh run download <run-id> -R synchz/focus-garden-android -n focus-garden-debug-apk -D fg-apk`
2. Verify the checksum: `sha256sum fg-apk/app-debug.apk` must equal the value in `fg-apk/app-debug.apk.sha256`.
3. Record the device:
   ```
   adb devices -l
   adb shell getprop ro.product.manufacturer
   adb shell getprop ro.product.model
   adb shell getprop ro.build.version.release
   adb shell getprop ro.build.version.sdk
   ```
4. Install and launch:
   ```
   adb install -r fg-apk/app-debug.apk
   adb shell am start -W -n org.synchz.focusgarden/.MainActivity
   ```
5. Capture evidence while you test:
   ```
   adb exec-out screencap -p > device-launch.png
   adb shell screenrecord /sdcard/fg-check.mp4   # Ctrl+C to stop, then: adb pull /sdcard/fg-check.mp4
   adb logcat -d -b crash > crash-log.txt
   ```

## Checks
Use the 1 minute preset where you can, so waiting is short.
- C1 Launch: the app opens without a crash and shows "Focus" with the presets 1, 15, 25 and 50 min. One is selected (25 min at first) and shows a check mark.
- C2 Presets: tap each preset. The selection moves and the ring shows that length (for example 01:00). While a session runs or is paused, the presets are disabled.
- C3 Start and Pause: tap Start. The text "Session running" shows and the time counts down once a second. Tap Pause: it shows "Paused" and the time stops. Wait 10 seconds: the time has not changed.
- C4 Resume: tap Resume. The countdown continues from the paused time, not from a lower or higher one.
- C5 Cancel: during a run, tap "Cancel session". A dialog "Discard this session?" opens. "Keep going" closes it and the session continues. Open it again and tap "Discard session": the timer stops, the screen returns to idle and no completion message shows.
- C6 Ring motion: with animations on, the ring fills smoothly and keeps moving between seconds, and does not jump back. Now set the system animation scale to "Animation off" (Developer options: Window, Transition and Animator duration scale), reopen the app: the ring only steps once a second, nothing animates, and the completion in C7 shows the finished sprout at once.
- C7 Completion: let a 1 minute session run out with the app open. Once only, the text "Session complete. Well done!" shows with a sprout that grows for under a second (animation scale on), and the ring is full. Tap Done: the screen returns to idle. Leave the app and return: the completion does not play again.
- C8 Completion in background: start a 1 minute session, press Home, wait 70 seconds, reopen the app. The completion message shows once and the session is not still running.
- C9 Swipe away: start a 15 minute session, note the time, swipe the app away from Recents, reopen after about 20 seconds. The session is still running, the remaining time is not higher than before and has gone down by about the time you waited. Repeat with a paused session: it is still paused and the remaining time is exactly the same.
- C10 Reboot while running: start a 15 minute session, reboot the phone, open the app. No session is running, the screen is idle, and the notice "Your session was interrupted by a restart. It was not counted." shows. No completion message shows.
- C11 Reboot while paused: pause a session, reboot, open the app. Same result as C10: interrupted, not counted, the time did not change into a completion.
- C12 Notice persistence: after C10 or C11, leave the app and reopen it (or rotate): the notice is still there. Tap Dismiss: it goes away. Close the app, swipe it away and reopen: the notice does not return.
- C13 Rotation: rotate during idle, running, paused and the completion message. No crash, the selected preset, remaining time and state are kept, the layout in landscape shows the ring beside the controls, and the completion does not replay.
- C14 Large text: set Font size to the largest and Display size to the largest (about 200%). The title, all four presets (they may wrap to more lines), the time inside the ring and every button stay fully visible and tappable, scrolling if needed.
- C15 Dark mode: switch the system to dark and back. The theme follows, text stays readable, and the launcher icon shows.
- C16 Airplane mode: turn it on. The app opens and runs a full session in C3 to C7 as before.
- C17 `crash-log.txt` has no entry for org.synchz.focusgarden.

## Results
The 7 December 2026 maintainer report is in [physical-device-check-2026-12-07.md](physical-device-check-2026-12-07.md).

| Item | Value |
|---|---|
| Device manufacturer and model | |
| Android version and API level | |
| APK sha256 | |
| CI run id | |
| Date | |

| Check | Pass, fail or not run | Notes |
|---|---|---|
| C1 to C17 | | one row each |

## Pass / fail
PASS only if C1 to C17 all pass on one physical phone. Keep the screenshot, the recording and the crash log with the results. Anything not done is reported as "not run" with the reason. A not run check means the result is not PASS.
