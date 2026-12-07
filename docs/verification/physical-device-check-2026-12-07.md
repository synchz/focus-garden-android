# Physical device check (2026-12-07)

Date: 2026-12-07

On 7 December 2026, Prikshit (the maintainer) tested the app on his own physical Android phone and reported it working.

The build was installed indirectly, not from the Android CI debug APK, so the APK SHA-256 was not verified.

No screen recording or per-check record was kept, so individual C1-C17 results are not recorded.

The maintainer accepted this report as the physical-device check that gates the merge to main.

Phone model, Android version and per-check results are not recorded.

## Related emulator evidence

The emulator gate on API 26 and API 36 is in [PR #7](https://github.com/synchz/focus-garden-android/pull/7) and [run 47865009511](https://github.com/synchz/focus-garden-android/actions/runs/47865009511). The record is [N08-emulator-gate.md](N08-emulator-gate.md). The phone checklist is [real-device-check.md](real-device-check.md).
