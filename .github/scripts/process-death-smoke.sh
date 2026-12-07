#!/usr/bin/env bash
# Real process death smoke check. Runs against an already booted emulator or device with the debug
# APK installed (launch-smoke.sh installs it).
#
# Starts a focus session through the UI, sends the app to the background, kills the process, starts
# the app again and fails unless the session was restored (status text and a cancel control are
# present). Then cancels the session through the UI so the device is left idle.
#
# Controls are found with `uiautomator dump`. The app sets testTagsAsResourceId on the Compose root
# and on the cancel dialog (its own window), so each test tag shows up as a resource-id. Taps use the
# centre of the node bounds.
# Evidence (UI dumps, screenshots, logcat, a step log) is written to the output directory.
set -euo pipefail

PACKAGE="org.synchz.focusgarden"
ACTIVITY="${PACKAGE}/.MainActivity"
OUT="${1:-process-death-evidence}"

TAG_START="focus_start"
TAG_STATUS="focus_session_status"
TAG_CANCEL="focus_cancel"
TAG_PAUSE="focus_pause"
TAG_RESUME="focus_resume"
TAG_CONFIRM="focus_cancel_confirm"

mkdir -p "$OUT"
LOG="$OUT/process-death-steps.log"
: > "$LOG"

log() { echo "$*" | tee -a "$LOG"; }

fail() {
  log "FAIL: $*"
  adb exec-out screencap -p > "$OUT/failure-screenshot.png" 2>/dev/null || true
  adb logcat -d > "$OUT/logcat.txt" 2>/dev/null || true
  exit 1
}

# Writes a UI dump to $1. Retries because uiautomator can fail while the UI is changing.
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

# Prints "x y" for the centre of the node whose resource-id is $2 in dump $1, or nothing.
node_center() {
  python3 - "$1" "$2" <<'PY'
import re, sys
import xml.etree.ElementTree as ET
path, rid = sys.argv[1], sys.argv[2]
try:
    root = ET.parse(path).getroot()
except ET.ParseError:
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

has_node() { [ -n "$(node_center "$1" "$2")" ]; }

# Waits up to $3 seconds for resource-id $2 to appear. Leaves the latest dump in $1.
wait_for_node() {
  local dump="$1" rid="$2" seconds="${3:-20}" i
  for ((i = 0; i < seconds; i++)); do
    dump_ui "$dump"
    if has_node "$dump" "$rid"; then return 0; fi
    sleep 1
  done
  return 1
}

tap_node() {
  local dump="$1" rid="$2" center
  center="$(node_center "$dump" "$rid")"
  [ -n "$center" ] || fail "no node with resource-id $rid to tap"
  log "tap $rid at $center"
  # shellcheck disable=SC2086
  adb shell input tap $center
}

adb logcat -c
adb shell am force-stop "$PACKAGE"

log "step 1: launch"
adb shell am start -W -n "$ACTIVITY" | tr -d '\r' | tee -a "$LOG"
wait_for_node "$OUT/ui-1-idle.xml" "$TAG_START" 30 \
  || fail "start button ($TAG_START) not found; are test tags exposed as resource ids?"
if has_node "$OUT/ui-1-idle.xml" "$TAG_STATUS"; then
  fail "a session is already active before the test; the device is not in a clean state"
fi

log "step 2: start a session"
tap_node "$OUT/ui-1-idle.xml" "$TAG_START"
wait_for_node "$OUT/ui-2-running.xml" "$TAG_STATUS" 20 || fail "session status ($TAG_STATUS) not shown after Start"
adb exec-out screencap -p > "$OUT/screenshot-1-running.png"

log "step 3: send the app to the background and kill the process"
adb shell input keyevent KEYCODE_HOME
sleep 2
pid_before="$(adb shell pidof "$PACKAGE" | tr -d '\r' || true)"
log "pid before kill: ${pid_before:-none}"
[ -n "$pid_before" ] || fail "process not running before kill"

# Kill the process the way the low memory killer would: SIGKILL to the app process while it is in
# the background. run-as works because the debug APK is debuggable. Fall back to 'am kill', then
# to 'am force-stop', and log which one ended the process.
process_gone() {
  local attempt
  for attempt in 1 2 3 4 5; do
    sleep 1
    if [ -z "$(adb shell pidof "$PACKAGE" | tr -d '\r' || true)" ]; then return 0; fi
  done
  return 1
}

kill_method=""
adb shell run-as "$PACKAGE" kill -9 "$pid_before" || log "NOTE: 'run-as kill -9' failed"
if process_gone; then
  kill_method="run-as kill -9 (SIGKILL while in the background)"
else
  log "NOTE: process still running after 'run-as kill -9'; trying 'am kill'"
  adb shell am kill "$PACKAGE" || true
  if process_gone; then
    kill_method="am kill (fallback)"
  else
    log "NOTE: process still running after 'am kill'; trying 'am force-stop'"
    adb shell am force-stop "$PACKAGE"
    sleep 1
    kill_method="am force-stop (last resort, not a background kill)"
  fi
fi
if [ -n "$(adb shell pidof "$PACKAGE" | tr -d '\r' || true)" ]; then
  fail "process still running after the kill attempts"
fi
log "process ended by: $kill_method"

log "step 4: relaunch and check the session was restored"
adb shell am start -W -n "$ACTIVITY" | tr -d '\r' | tee -a "$LOG"
wait_for_node "$OUT/ui-3-restored.xml" "$TAG_STATUS" 30 \
  || fail "session status ($TAG_STATUS) missing after restart: the session was not restored"
if ! has_node "$OUT/ui-3-restored.xml" "$TAG_CANCEL" \
  || { ! has_node "$OUT/ui-3-restored.xml" "$TAG_PAUSE" && ! has_node "$OUT/ui-3-restored.xml" "$TAG_RESUME"; }; then
  fail "cancel and pause or resume controls missing after restart"
fi
if has_node "$OUT/ui-3-restored.xml" "$TAG_START"; then
  fail "the Start button is shown after restart: the screen is Idle"
fi
adb exec-out screencap -p > "$OUT/screenshot-2-restored.png"
log "OK: session restored after process death (status and cancel controls present)"

log "step 5: cancel through the UI to leave Idle"
tap_node "$OUT/ui-3-restored.xml" "$TAG_CANCEL"
wait_for_node "$OUT/ui-4-confirm.xml" "$TAG_CONFIRM" 10 || fail "cancel confirmation ($TAG_CONFIRM) not shown"
tap_node "$OUT/ui-4-confirm.xml" "$TAG_CONFIRM"
wait_for_node "$OUT/ui-5-idle.xml" "$TAG_START" 10 || fail "Start button not shown after cancel; not Idle"
if has_node "$OUT/ui-5-idle.xml" "$TAG_STATUS"; then
  fail "session status still shown after cancel"
fi
adb exec-out screencap -p > "$OUT/screenshot-3-idle.png"

adb logcat -d > "$OUT/logcat.txt"
if grep -A3 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -q "Process: ${PACKAGE}"; then
  fail "logcat contains FATAL EXCEPTION for $PACKAGE"
fi
log "OK: no FATAL EXCEPTION for $PACKAGE in logcat"
log "Process death smoke check passed."
