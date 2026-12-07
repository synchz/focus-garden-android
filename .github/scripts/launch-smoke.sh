#!/usr/bin/env bash
# Launch smoke check. Runs against an already booted emulator or device.
# Installs the debug APK, starts MainActivity, and fails if the start is not reported as ok,
# the process is not alive afterwards, or the log holds a crash for the app package.
# Evidence (screenshot and logcat) is written to the output directory.
set -euo pipefail

PACKAGE="org.synchz.focusgarden"
ACTIVITY="${PACKAGE}/.MainActivity"
APK="${1:-app/build/outputs/apk/debug/app-debug.apk}"
OUT="${2:-launch-evidence}"

mkdir -p "$OUT"

adb install -r "$APK"
adb logcat -c || echo "warning: could not clear logcat"

start_output="$(adb shell am start -W -n "$ACTIVITY" | tr -d '\r')"
echo "$start_output"
if ! grep -q "Status: ok" <<<"$start_output"; then
  echo "FAIL: am start did not report Status: ok" >&2
  adb logcat -d > "$OUT/logcat.txt" || true
  exit 1
fi

sleep 5

adb exec-out screencap -p > "$OUT/launch-screenshot.png"
adb logcat -d > "$OUT/logcat.txt"

pid="$(adb shell pidof "$PACKAGE" | tr -d '\r' || true)"
if [ -z "$pid" ]; then
  echo "FAIL: $PACKAGE is not running after launch" >&2
  exit 1
fi
echo "OK: $PACKAGE running with pid $pid"

if grep -A3 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -q "Process: ${PACKAGE}"; then
  echo "FAIL: logcat contains FATAL EXCEPTION for $PACKAGE" >&2
  exit 1
fi
echo "OK: no FATAL EXCEPTION for $PACKAGE in logcat"
