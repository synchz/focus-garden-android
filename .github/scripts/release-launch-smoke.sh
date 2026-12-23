#!/usr/bin/env bash
# Release launch smoke (FG-07). Runs against an already booted emulator or device.
#
# R8 defects (a missing keep rule, a class renamed that is loaded by name) only show at run time,
# so this installs the minified release APK and drives the paths that use reflection or generated
# code: Hilt creates the application and activity components and each tab's ViewModel, Room opens
# the database by its generated _Impl class, and starting a session writes to it.
#
# The APK must be signed by the caller (CI signs the unsigned APK with the runner's throwaway debug
# key). The release build is not debuggable, so run-as based checks (process-death-smoke.sh) do
# not apply to it.
#
# Usage: release-launch-smoke.sh <signed-release.apk> [evidence-dir]
set -euo pipefail

PACKAGE="org.synchz.focusgarden"
APK="${1:?usage: release-launch-smoke.sh <signed-release.apk> [evidence-dir]}"
OUT="${2:-launch-evidence/release}"
HERE="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "$OUT"

fail() {
  echo "FAIL: $*" >&2
  adb logcat -d > "$OUT/logcat.txt" 2>/dev/null || true
  adb exec-out screencap -p > "$OUT/failure-screenshot.png" 2>/dev/null || true
  exit 1
}

# A debug build signed with another key may be installed; start from a clean install.
adb uninstall "$PACKAGE" >/dev/null 2>&1 || true

# Installs, starts MainActivity, checks the process and logcat.
bash "$HERE/launch-smoke.sh" "$APK" "$OUT"

if adb shell dumpsys package "$PACKAGE" | tr -d '\r' | grep -E '^ *(pkgFlags|flags)=' | grep -q DEBUGGABLE; then
  fail "the installed release build is debuggable"
fi
echo "OK: installed build is not debuggable"

dump_ui() {
  local target="$1" attempt
  for attempt in 1 2 3 4 5; do
    if adb shell uiautomator dump /sdcard/window_dump.xml >/dev/null 2>&1 \
      && adb pull /sdcard/window_dump.xml "$target" >/dev/null 2>&1; then
      return 0
    fi
    sleep 1
  done
  fail "uiautomator dump failed after 5 attempts"
}

node_center() {
  python3 - "$1" "$2" <<'PY'
import re, sys
import xml.etree.ElementTree as ET
path, rid = sys.argv[1], sys.argv[2]
try:
    root = ET.parse(path).getroot()
except (ET.ParseError, OSError):
    sys.exit(0)
for node in root.iter("node"):
    if node.get("resource-id") == rid:
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
        if m:
            x1, y1, x2, y2 = map(int, m.groups())
            print((x1 + x2) // 2, (y1 + y2) // 2)
            break
PY
}

# wait_for <name> <resource-id> [seconds]: waits until the node is on screen.
wait_for() {
  local name="$1" rid="$2" seconds="${3:-20}" i
  for ((i = 0; i < seconds; i++)); do
    dump_ui "$OUT/ui-$name.xml"
    [ -n "$(node_center "$OUT/ui-$name.xml" "$rid")" ] && { echo "OK: $rid shown ($name)"; return 0; }
    sleep 1
  done
  fail "$rid not shown within ${seconds}s ($name)"
}

# tap <name> <resource-id>: taps the node found in the last dump of <name>.
tap() {
  local center
  center="$(node_center "$OUT/ui-$1.xml" "$2")"
  [ -n "$center" ] || fail "no node $2 to tap ($1)"
  # shellcheck disable=SC2086
  adb shell input tap $center
}

alive_and_clean() {
  [ -n "$(adb shell pidof "$PACKAGE" | tr -d '\r' || true)" ] || fail "$PACKAGE is not running after $1"
  adb logcat -d > "$OUT/logcat.txt"
  if grep -A3 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -q "Process: ${PACKAGE}"; then
    fail "FATAL EXCEPTION for $PACKAGE after $1"
  fi
  echo "OK: running, no crash after $1"
}

# Fresh install: Focus is idle, Garden and History are empty. The Ready.Empty states (not Loading
# or Error) mean each ViewModel was created by Hilt and read the Room database.
wait_for focus-idle focus_start 30
tap focus-idle nav_garden
wait_for garden garden_empty
alive_and_clean "opening Garden"
tap garden nav_history
wait_for history history_empty
alive_and_clean "opening History"
tap history nav_focus
wait_for focus-again focus_start
# Starting a session writes to Room inside a transaction.
tap focus-again focus_start
wait_for running focus_pause
alive_and_clean "starting a session"
adb exec-out screencap -p > "$OUT/release-running.png" || true

# Leave the device clean for whatever runs next.
adb uninstall "$PACKAGE" >/dev/null 2>&1 || true
echo "OK: release launch smoke passed"
