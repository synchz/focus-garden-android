#!/usr/bin/env bash
# Emulator gate user flow. Runs against an already booted emulator with the debug APK installed.
#
# Stages (each logged to steps.log with a screenshot after each step):
#   a  clear data, launch, start a 1 minute session, assert running
#   b  pause, assert paused
#   c  resume, assert running
#   d  let the session finish (1 minute preset, waits up to 90s), assert the completed message
#   e  start a 25 minute session, background it, kill the process (strict, like
#      process-death-smoke.sh), relaunch, assert it was restored and still running
#   f  real reboot (adb reboot), relaunch, assert per the restore policy in
#      docs/architecture/001-architecture-decision.md: no active session (no status, no remaining
#      time, no pause/cancel controls, Start shown), the one time interruption notice is shown, no
#      completion was recorded for it, then dismiss it, assert it is gone, relaunch, assert it
#      stays gone.
#   g  bottom navigation: open History and assert exactly one completed session (the one of stage d;
#      the session interrupted by the reboot earned nothing), open Garden and assert one plant, go
#      back to Focus and assert it is still idle.
#
# "No credit" is asserted through what the UI exposes: no completed message and no celebration
# after the reboot, and a lifetime count of one in History and Garden in stage g. Credit logic itself
# is asserted by ProcessRestartTest in :core:data (simulated reboot, interrupted, empty completed
# list).
#
# Usage: emulator-gate-flow.sh [output-dir]
set -uo pipefail

PACKAGE="org.synchz.focusgarden"
ACTIVITY="${PACKAGE}/.MainActivity"
OUT="${1:-gate-evidence/flow}"
RUNNING_TEXT="Session running"
PAUSED_TEXT="Paused"

TAG_START="focus_start"
TAG_STATUS="focus_session_status"
TAG_CANCEL="focus_cancel"
TAG_PAUSE="focus_pause"
TAG_RESUME="focus_resume"
TAG_REMAINING="focus_remaining"
TAG_COMPLETED="focus_completed_message"
TAG_CELEBRATION="focus_celebration"
TAG_DONE="focus_done"
TAG_NOTICE="focus_interrupted_notice"
TAG_DISMISS="focus_interrupted_dismiss"
TAG_PRESET_1="focus_preset_MINUTES_1"
TAG_PRESET_25="focus_preset_MINUTES_25"
TAG_TITLE="focus_title"
TAG_NAV_FOCUS="nav_focus"
TAG_NAV_GARDEN="nav_garden"
TAG_NAV_HISTORY="nav_history"
TAG_HISTORY_COUNT="history_lifetime_count"
TAG_HISTORY_EMPTY="history_empty"
TAG_GARDEN_COUNT="garden_lifetime_count"
TAG_GARDEN_EMPTY="garden_empty"

mkdir -p "$OUT"
LOG="$OUT/steps.log"
: > "$LOG"

STAGES=(a b c d e f g)
declare -A RESULT
for s in "${STAGES[@]}"; do RESULT[$s]="NOT RUN"; done
CURRENT=""
SHOT=0

log() { echo "$*" | tee -a "$LOG"; }

summary() {
  local line="SUMMARY:" s
  for s in "${STAGES[@]}"; do line="$line $s=${RESULT[$s]};"; done
  log "$line"
}

stage_start() { CURRENT="$1"; log "== stage $1: $2"; }
stage_pass() { RESULT[$CURRENT]="PASS"; log "stage $CURRENT: PASS"; }

fail() {
  log "FAIL (stage ${CURRENT:-none}): $*"
  [ -z "$CURRENT" ] || RESULT[$CURRENT]="FAIL"
  adb exec-out screencap -p > "$OUT/failure-screenshot.png" 2>/dev/null || true
  adb logcat -d > "$OUT/logcat.txt" 2>/dev/null || true
  summary
  exit 1
}

shot() {
  SHOT=$((SHOT + 1))
  adb exec-out screencap -p > "$(printf '%s/screenshot-%02d-%s.png' "$OUT" "$SHOT" "$1")" 2>/dev/null || true
}

dump_raw() {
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

# Dumps the UI to $1. When another package's ANR or crash dialog (android:id/aerr_close) covers the
# screen, as Pixel Launcher's can on API 36 right after a reboot, the dump shows only that dialog:
# it is logged, saved, closed and the dump is taken again. A dialog of this app is an app fault and
# fails the stage.
dump_ui() {
  local target="$1" attempt focus pkg
  dump_raw "$target"
  for attempt in 1 2 3; do
    grep -q 'resource-id="android:id/aerr_close"' "$target" 2>/dev/null || return 0
    focus="$(adb shell dumpsys window 2>/dev/null | grep mCurrentFocus | tr -d '\r' || true)"
    pkg="$(echo "$focus" | sed -n -E 's/.*(Not Responding|Application Error): *([A-Za-z0-9_.]+).*/\2/p' | head -1)"
    cp "$target" "$OUT/system-dialog-$(date +%s)-$attempt.xml" 2>/dev/null || true
    [ "$pkg" = "$PACKAGE" ] && fail "$PACKAGE shows its own ANR or crash dialog (${focus})"
    log "NOTE: closing a system dialog of another package (${pkg:-unknown}): ${focus}"
    tap_node "$target" android:id/aerr_close
    sleep 2
    dump_raw "$target"
  done
  grep -q 'resource-id="android:id/aerr_close"' "$target" 2>/dev/null \
    && fail "a system dialog (${pkg:-unknown package}) still covers the screen after 3 attempts to close it"
  return 0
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

node_text() {
  python3 - "$1" "$2" <<'PY'
import sys
import xml.etree.ElementTree as ET
path, rid = sys.argv[1], sys.argv[2]
try:
    root = ET.parse(path).getroot()
except (ET.ParseError, OSError):
    sys.exit(0)
for node in root.iter("node"):
    if node.get("resource-id") == rid:
        print(node.get("text", ""))
        break
PY
}

has_node() { [ -n "$(node_center "$1" "$2")" ]; }

wait_for_node() {
  local dump="$1" rid="$2" seconds="${3:-20}" i
  for ((i = 0; i < seconds; i++)); do
    dump_ui "$dump"
    if has_node "$dump" "$rid"; then return 0; fi
    sleep 1
  done
  return 1
}

# Waits until resource-id $2 has text $3 (up to $4 seconds).
wait_for_text() {
  local dump="$1" rid="$2" want="$3" seconds="${4:-15}" i
  for ((i = 0; i < seconds; i++)); do
    dump_ui "$dump"
    [ "$(node_text "$dump" "$rid")" = "$want" ] && return 0
    sleep 1
  done
  return 1
}

# Waits until resource-id $2 is absent.
wait_for_gone() {
  local dump="$1" rid="$2" seconds="${3:-15}" i
  for ((i = 0; i < seconds; i++)); do
    dump_ui "$dump"
    has_node "$dump" "$rid" || return 0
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

launch() {
  adb shell am start -W -n "$ACTIVITY" | tr -d '\r' | tee -a "$LOG" | grep -q "Status: ok" \
    || fail "am start did not report Status: ok"
}

# Asserts that no session is active: Start shown, and no status, pause, resume or cancel. The remaining time
# (focus_remaining) is not checked: the idle screen shows the preset length there.
assert_idle() {
  local dump="$1" rid
  has_node "$dump" "$TAG_START" || fail "Start control ($TAG_START) not shown: a session may still be active"
  for rid in "$TAG_STATUS" "$TAG_PAUSE" "$TAG_RESUME" "$TAG_CANCEL"; do
    if has_node "$dump" "$rid"; then fail "$rid is shown, but no session should be active"; fi
  done
}

kill_in_background() {
  local pid i
  adb shell input keyevent KEYCODE_HOME
  sleep 2
  pid="$(adb shell pidof "$PACKAGE" | tr -d '\r' || true)"
  [ -n "$pid" ] || fail "process not running before kill"
  gone() {
    for i in 1 2 3 4 5; do
      sleep 1
      [ -z "$(adb shell pidof "$PACKAGE" | tr -d '\r' || true)" ] && return 0
    done
    return 1
  }
  adb shell run-as "$PACKAGE" kill -9 "$pid" || log "NOTE: 'run-as kill -9' failed"
  if gone; then
    log "process ended by run-as kill -9"
  else
    log "NOTE: process still running; trying 'am kill'"
    adb shell am kill "$PACKAGE" || log "NOTE: 'am kill' failed"
    gone || fail "neither 'run-as kill -9' nor 'am kill' ended the process (force-stop is not accepted)"
    log "process ended by am kill"
  fi
}

adb logcat -c || echo "warning: could not clear logcat"
adb shell pm clear "$PACKAGE" >/dev/null || true

# Stage a
stage_start a "clear data, launch, start a 1 minute session"
launch
wait_for_node "$OUT/ui-a1-idle.xml" "$TAG_START" 30 || fail "Start ($TAG_START) not found after launch"
assert_idle "$OUT/ui-a1-idle.xml"
shot a1-idle
tap_node "$OUT/ui-a1-idle.xml" "$TAG_PRESET_1"
sleep 1
dump_ui "$OUT/ui-a2-preset.xml"
tap_node "$OUT/ui-a2-preset.xml" "$TAG_START"
wait_for_text "$OUT/ui-a3-running.xml" "$TAG_STATUS" "$RUNNING_TEXT" 20 \
  || fail "status is '$(node_text "$OUT/ui-a3-running.xml" "$TAG_STATUS")', expected '$RUNNING_TEXT'"
shot a3-running
stage_pass

# Stage b
stage_start b "pause"
tap_node "$OUT/ui-a3-running.xml" "$TAG_PAUSE"
wait_for_text "$OUT/ui-b-paused.xml" "$TAG_STATUS" "$PAUSED_TEXT" 15 \
  || fail "status is '$(node_text "$OUT/ui-b-paused.xml" "$TAG_STATUS")', expected '$PAUSED_TEXT'"
has_node "$OUT/ui-b-paused.xml" "$TAG_RESUME" || fail "Resume control not shown while paused"
shot b-paused
stage_pass

# Stage c
stage_start c "resume"
tap_node "$OUT/ui-b-paused.xml" "$TAG_RESUME"
wait_for_text "$OUT/ui-c-running.xml" "$TAG_STATUS" "$RUNNING_TEXT" 15 \
  || fail "status is '$(node_text "$OUT/ui-c-running.xml" "$TAG_STATUS")', expected '$RUNNING_TEXT'"
shot c-running
stage_pass

# Stage d. The shortest preset is 1 minute, so the session is let to run out (at most 90s). The
# foreground ticker completes it.
stage_start d "finish: wait up to 90s for the 1 minute session to complete"
wait_for_node "$OUT/ui-d-completed.xml" "$TAG_COMPLETED" 90 \
  || fail "completed message ($TAG_COMPLETED) not shown within 90s"
if has_node "$OUT/ui-d-completed.xml" "$TAG_STATUS"; then fail "session status still shown after completion"; fi
shot d-completed
tap_node "$OUT/ui-d-completed.xml" "$TAG_DONE"
wait_for_node "$OUT/ui-d-idle.xml" "$TAG_START" 15 || fail "Start not shown after Done"
assert_idle "$OUT/ui-d-idle.xml"
if has_node "$OUT/ui-d-idle.xml" "$TAG_COMPLETED"; then fail "completed message still shown after Done"; fi
shot d-idle
stage_pass

# Stage e
stage_start e "start a 25 minute session, background kill, relaunch, restored"
tap_node "$OUT/ui-d-idle.xml" "$TAG_PRESET_25"
sleep 1
dump_ui "$OUT/ui-e1-preset.xml"
tap_node "$OUT/ui-e1-preset.xml" "$TAG_START"
wait_for_text "$OUT/ui-e2-running.xml" "$TAG_STATUS" "$RUNNING_TEXT" 20 \
  || fail "status is '$(node_text "$OUT/ui-e2-running.xml" "$TAG_STATUS")', expected '$RUNNING_TEXT'"
shot e1-running
kill_in_background
launch
wait_for_text "$OUT/ui-e3-restored.xml" "$TAG_STATUS" "$RUNNING_TEXT" 30 \
  || fail "after the kill the status is '$(node_text "$OUT/ui-e3-restored.xml" "$TAG_STATUS")', expected '$RUNNING_TEXT' (session not restored)"
has_node "$OUT/ui-e3-restored.xml" "$TAG_START" && fail "Start shown after the kill: the session was reset"
has_node "$OUT/ui-e3-restored.xml" "$TAG_PAUSE" || fail "Pause control missing after the kill"
shot e2-restored
stage_pass

# Stage f
stage_start f "real reboot, interrupted, notice shown once, no credit"
adb reboot || fail "adb reboot failed"
sleep 5
adb wait-for-device
booted=""
for ((i = 0; i < 240; i++)); do
  if [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; then booted=1; break; fi
  sleep 1
done
[ -n "$booted" ] || fail "sys.boot_completed not 1 within 240s after reboot"
log "boot completed; boot_count=$(adb shell settings get global boot_count | tr -d '\r')"
sleep 5
adb shell input keyevent KEYCODE_WAKEUP
# Not KEYCODE_MENU (82): right after a reboot it goes to a launcher that may still be starting, and on
# API 36 Pixel Launcher then hit an input dispatch ANR whose dialog covered the app.
adb shell wm dismiss-keyguard || log "NOTE: 'wm dismiss-keyguard' failed"
sleep 2
launch
wait_for_node "$OUT/ui-f1-after-reboot.xml" "$TAG_NOTICE" 40 \
  || fail "interruption notice ($TAG_NOTICE) not shown after the reboot"
assert_idle "$OUT/ui-f1-after-reboot.xml"
has_node "$OUT/ui-f1-after-reboot.xml" "$TAG_COMPLETED" && fail "completed message shown after the reboot: a session was credited"
has_node "$OUT/ui-f1-after-reboot.xml" "$TAG_CELEBRATION" && fail "celebration shown after the reboot: a session was credited"
log "notice text: '$(node_text "$OUT/ui-f1-after-reboot.xml" "$TAG_NOTICE")'"
shot f1-notice
tap_node "$OUT/ui-f1-after-reboot.xml" "$TAG_DISMISS"
wait_for_gone "$OUT/ui-f2-dismissed.xml" "$TAG_NOTICE" 15 || fail "notice still shown after Dismiss"
has_node "$OUT/ui-f2-dismissed.xml" "$TAG_DISMISS" && fail "dismiss button still shown after Dismiss"
assert_idle "$OUT/ui-f2-dismissed.xml"
shot f2-dismissed
adb shell am force-stop "$PACKAGE"
launch
wait_for_node "$OUT/ui-f3-relaunch.xml" "$TAG_START" 30 || fail "Start not shown after the second relaunch"
sleep 2
dump_ui "$OUT/ui-f3-relaunch.xml"
has_node "$OUT/ui-f3-relaunch.xml" "$TAG_NOTICE" && fail "notice came back after relaunch"
assert_idle "$OUT/ui-f3-relaunch.xml"
shot f3-relaunch
stage_pass

# Stage g
stage_start g "bottom navigation: History and Garden show the one completed session, Focus stays idle"
has_node "$OUT/ui-f3-relaunch.xml" "$TAG_NAV_HISTORY" || fail "navigation item $TAG_NAV_HISTORY not shown"
tap_node "$OUT/ui-f3-relaunch.xml" "$TAG_NAV_HISTORY"
wait_for_node "$OUT/ui-g1-history.xml" "$TAG_HISTORY_COUNT" 20 || fail "History lifetime count not shown"
has_node "$OUT/ui-g1-history.xml" "$TAG_HISTORY_EMPTY" && fail "History is empty, but stage d completed a session"
count="$(node_text "$OUT/ui-g1-history.xml" "$TAG_HISTORY_COUNT")"
[ "$count" = "1" ] || fail "History lifetime count is '$count', expected '1' (stage d only; no credit after the reboot)"
has_node "$OUT/ui-g1-history.xml" "$TAG_TITLE" && fail "Focus title still shown on the History tab"
shot g1-history
tap_node "$OUT/ui-g1-history.xml" "$TAG_NAV_GARDEN"
wait_for_node "$OUT/ui-g2-garden.xml" "$TAG_GARDEN_COUNT" 20 || fail "Garden lifetime count not shown"
has_node "$OUT/ui-g2-garden.xml" "$TAG_GARDEN_EMPTY" && fail "Garden is empty, but stage d completed a session"
garden_count="$(node_text "$OUT/ui-g2-garden.xml" "$TAG_GARDEN_COUNT")"
[ "$garden_count" = "1 plant grown" ] || fail "Garden lifetime count is '$garden_count', expected '1 plant grown'"
shot g2-garden
tap_node "$OUT/ui-g2-garden.xml" "$TAG_NAV_FOCUS"
wait_for_node "$OUT/ui-g3-focus.xml" "$TAG_START" 20 || fail "Start not shown after returning to Focus"
assert_idle "$OUT/ui-g3-focus.xml"
shot g3-focus
stage_pass

adb logcat -d > "$OUT/logcat.txt" 2>/dev/null || true
if grep -A3 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -q "Process: ${PACKAGE}"; then
  fail "logcat contains FATAL EXCEPTION for $PACKAGE"
fi
summary
exit 0
