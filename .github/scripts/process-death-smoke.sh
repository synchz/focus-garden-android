#!/usr/bin/env bash
# Real process death smoke check. Runs against an already booted emulator or device with the debug
# APK installed (launch-smoke.sh installs it).
#
# Starts a focus session through the UI, sends the app to the background, kills the process, starts
# the app again and fails unless the session was restored. Then cancels the session through the UI
# so the device is left idle.
#
# Scenarios (env var SCENARIO):
#   strict (default)  The process must end by a genuine background kill: 'run-as kill -9' or, if that
#                     does not end it, 'am kill' while the app is in the background. 'am force-stop'
#                     is not accepted; if neither kill ends the process the check fails.
#   force-stop        Uses 'am force-stop'. Reported separately as the "force-stop scenario".
#
# Restore assertions: the status text is the running text (not paused), no Start control is shown,
# and the remaining time (resource id focus_remaining, text mm:ss) is not higher than before the
# kill and dropped by no more than the measured wall time between the two reads plus 5 seconds.
#
# An ANR or crash dialog is saved as evidence (UI dump and screenshot). It is closed and the dump taken
# again only when both 'dumpsys window' and the dialog title positively name another package (for
# example the launcher). One of this app fails the check, and so does one whose owner is unknown or
# contradictory, or when 'dumpsys window' fails.
#
# Controls are found with `uiautomator dump`. The app sets testTagsAsResourceId on the Compose root
# and on the cancel dialog (its own window), so each test tag shows up as a resource-id. Taps use the
# centre of the node bounds.
# Evidence (UI dumps, screenshots, logcat, a step log) is written to the output directory.
set -euo pipefail

PACKAGE="org.synchz.focusgarden"
APP_LABEL="Focus Garden"
ACTIVITY="${PACKAGE}/.MainActivity"
OUT="${1:-process-death-evidence}"
SCENARIO="${SCENARIO:-strict}"
case "$SCENARIO" in
  strict) LABEL="strict background kill scenario" ;;
  force-stop) LABEL="force-stop scenario" ;;
  *) echo "FAIL: unknown SCENARIO '$SCENARIO' (use strict or force-stop)" >&2; exit 1 ;;
esac
TOLERANCE_SECONDS=5
RUNNING_TEXT="Session running"

TAG_START="focus_start"
TAG_STATUS="focus_session_status"
TAG_CANCEL="focus_cancel"
TAG_PAUSE="focus_pause"
TAG_RESUME="focus_resume"
TAG_CONFIRM="focus_cancel_confirm"
TAG_REMAINING="focus_remaining"

mkdir -p "$OUT"
LOG="$OUT/process-death-steps.log"
: > "$LOG"

log() { echo "$*" | tee -a "$LOG"; }
log "scenario: $LABEL"

fail() {
  log "FAIL: $*"
  adb exec-out screencap -p > "$OUT/failure-screenshot.png" 2>/dev/null || true
  adb logcat -d > "$OUT/logcat.txt" 2>/dev/null || true
  exit 1
}

# Writes a raw UI dump to $1. Retries because uiautomator can fail while the UI is changing.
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

# Prints the app name that an ANR or crash dialog title names ("X isn't responding", "X keeps
# stopping", "X has stopped"), or nothing when the title is missing or has another form.
dialog_title_app() {
  printf '%s\n' "$1" | sed -n -E \
    -e "s/^(.+) (isn't|isn’t) responding$/\\1/p" \
    -e 's/^(.+) (keeps stopping|has stopped)$/\1/p' | head -1
}

# Decides who owns the ANR or crash dialog in dump $1. Sets DIALOG_FOCUS (the mCurrentFocus lines),
# DIALOG_PKG, DIALOG_TITLE, DIALOG_TITLE_APP and DIALOG_VERDICT, one of:
#   other    both the focused window (dumpsys window) and the dialog title positively name a
#            package or app that is not this one: the dialog may be closed
#   own      either source names this app: an app fault
#   unknown  'dumpsys window' failed or printed no focus, or the package or the title is missing,
#            unrecognized or contradictory: ownership is not proven, so the dialog is not closed
classify_dialog() {
  local dump="$1" out pkgs count
  DIALOG_FOCUS="" DIALOG_PKG="" DIALOG_TITLE="" DIALOG_TITLE_APP="" DIALOG_VERDICT=unknown
  DIALOG_TITLE="$(node_text "$dump" android:id/alertTitle)"
  DIALOG_TITLE_APP="$(dialog_title_app "$DIALOG_TITLE")"
  if ! out="$(adb shell dumpsys window 2>&1)"; then
    DIALOG_FOCUS="dumpsys window failed: $(printf '%s' "$out" | tr -d '\r' | head -3 | tr '\n' ' ')"
    return 0
  fi
  DIALOG_FOCUS="$(printf '%s\n' "$out" | tr -d '\r' | grep mCurrentFocus | sed 's/^ *//' | tr '\n' ' ' || true)"
  pkgs="$(printf '%s\n' "$out" | tr -d '\r' | grep mCurrentFocus \
    | sed -n -E 's/.*(Not Responding|Application Error): *([A-Za-z0-9_.]+).*/\2/p' | sort -u || true)"
  count="$(printf '%s' "$pkgs" | grep -c . || true)"
  [ "$count" -eq 1 ] && DIALOG_PKG="$pkgs"
  if [ "$DIALOG_PKG" = "$PACKAGE" ] || [ "$DIALOG_TITLE_APP" = "$APP_LABEL" ] \
    || printf '%s\n' "$pkgs" | grep -qxF "$PACKAGE" || [[ "$DIALOG_TITLE" == "$APP_LABEL"* ]]; then
    DIALOG_VERDICT=own
  elif [ -n "$DIALOG_PKG" ] && [ -n "$DIALOG_TITLE_APP" ]; then
    DIALOG_VERDICT=other
  fi
}

# Writes a UI dump to $1. uiautomator dumps only the focused window, so when another package's ANR
# or crash dialog (android:id/aerr_close) covers the app the dump holds only that dialog. In run
# 51457344899 (API 34) "Pixel Launcher isn't responding" covered the idle Focus screen right after
# launch. The dialog's dump and a screenshot are always saved as evidence. It is closed with "Close
# app" and the dump taken again only when its ownership is positively another package (see
# classify_dialog). A dialog of this app, or one whose owner is unknown or contradictory, fails the
# check. test-process-death-smoke.sh tests this with a fake adb.
dump_ui() {
  local target="$1" attempt stamp
  dump_raw "$target"
  for attempt in 1 2 3; do
    grep -q 'resource-id="android:id/aerr_close"' "$target" 2>/dev/null || return 0
    stamp="$(date +%s)-$attempt"
    cp "$target" "$OUT/system-dialog-$stamp.xml" 2>/dev/null || true
    adb exec-out screencap -p > "$OUT/system-dialog-$stamp.png" 2>/dev/null || true
    classify_dialog "$target"
    log "system dialog: verdict=$DIALOG_VERDICT package='${DIALOG_PKG:-unknown}' title='$DIALOG_TITLE' focus: ${DIALOG_FOCUS:-none} (evidence system-dialog-$stamp.xml/.png)"
    case "$DIALOG_VERDICT" in
      own) fail "$PACKAGE shows its own ANR or crash dialog ('$DIALOG_TITLE', ${DIALOG_FOCUS:-no focus})" ;;
      other) ;;
      *) fail "an ANR or crash dialog of unknown or contradictory ownership covers the screen (package '${DIALOG_PKG:-unknown}', title '$DIALOG_TITLE', ${DIALOG_FOCUS:-no focus}); not closing it" ;;
    esac
    log "NOTE: closing a system dialog of another package ($DIALOG_PKG): '$DIALOG_TITLE'"
    tap_node "$target" android:id/aerr_close
    sleep 2
    dump_raw "$target"
  done
  grep -q 'resource-id="android:id/aerr_close"' "$target" 2>/dev/null \
    && fail "a system dialog (${DIALOG_PKG:-unknown package}) still covers the screen after 3 attempts to close it"
  return 0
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

# Prints the text attribute of the node whose resource-id is $2 in dump $1, or nothing.
node_text() {
  python3 - "$1" "$2" <<'PY'
import sys
import xml.etree.ElementTree as ET
path, rid = sys.argv[1], sys.argv[2]
try:
    root = ET.parse(path).getroot()
except ET.ParseError:
    sys.exit(0)
for node in root.iter("node"):
    if node.get("resource-id") == rid:
        print(node.get("text", ""))
        break
PY
}

# Prints mm:ss (or h:mm:ss) as seconds. Prints nothing when the text is not a time.
to_seconds() {
  python3 - "$1" <<'PY'
import re, sys
m = re.fullmatch(r"\s*(?:(\d+):)?(\d{1,2}):(\d{2})\s*", sys.argv[1])
if m:
    h, mi, se = (int(g) if g else 0 for g in m.groups())
    print(h * 3600 + mi * 60 + se)
PY
}

now() { date +%s.%N; }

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

# test-process-death-smoke.sh sources this file to test the functions above with a fake adb.
if [[ "${BASH_SOURCE[0]}" != "$0" ]]; then
  return 0
fi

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

# Read the remaining time before the kill (retry: the node can be missing while the screen settles).
remaining_before=""
for attempt in 1 2 3 4 5; do
  dump_ui "$OUT/ui-2b-before-kill.xml"
  t_read_before="$(now)"
  remaining_before="$(node_text "$OUT/ui-2b-before-kill.xml" "$TAG_REMAINING")"
  [ -z "$(to_seconds "$remaining_before")" ] || break
  remaining_before=""
  sleep 1
done
[ -n "$remaining_before" ] || fail "remaining time node ($TAG_REMAINING) with an mm:ss text not found before the kill"
status_before="$(node_text "$OUT/ui-2b-before-kill.xml" "$TAG_STATUS")"
log "before kill: status='$status_before' remaining='$remaining_before'"
[ "$status_before" = "$RUNNING_TEXT" ] \
  || fail "status text before the kill is '$status_before', expected '$RUNNING_TEXT'"

log "step 3: send the app to the background and kill the process ($LABEL)"
adb shell input keyevent KEYCODE_HOME
sleep 2
pid_before="$(adb shell pidof "$PACKAGE" | tr -d '\r' || true)"
log "pid before kill: ${pid_before:-none}"
[ -n "$pid_before" ] || fail "process not running before kill"

process_gone() {
  local attempt
  for attempt in 1 2 3 4 5; do
    sleep 1
    if [ -z "$(adb shell pidof "$PACKAGE" | tr -d '\r' || true)" ]; then return 0; fi
  done
  return 1
}

kill_method=""
if [ "$SCENARIO" = "force-stop" ]; then
  adb shell am force-stop "$PACKAGE"
  process_gone || fail "process still running after 'am force-stop'"
  kill_method="am force-stop (force-stop scenario)"
else
  # Strict: SIGKILL to the app process while it is in the background, as the low memory killer does.
  # run-as works because the debug APK is debuggable. 'am kill' only kills a backgrounded app. If
  # neither ends the process the check fails; force-stop is not a fallback here.
  adb shell run-as "$PACKAGE" kill -9 "$pid_before" || log "NOTE: 'run-as kill -9' failed"
  if process_gone; then
    kill_method="run-as kill -9 (SIGKILL while in the background)"
  else
    log "NOTE: process still running after 'run-as kill -9'; trying 'am kill'"
    adb shell am kill "$PACKAGE" || log "NOTE: 'am kill' failed"
    if process_gone; then
      kill_method="am kill (background kill)"
    else
      fail "strict scenario: neither 'run-as kill -9' nor 'am kill' ended the process; force-stop is not accepted here"
    fi
  fi
fi
t_kill="$(now)"
log "process ended by: $kill_method (kill time: $t_kill)"

log "step 4: relaunch and check the session was restored"
adb shell am start -W -n "$ACTIVITY" | tr -d '\r' | tee -a "$LOG"
wait_for_node "$OUT/ui-3-restored.xml" "$TAG_STATUS" 30 \
  || fail "session status ($TAG_STATUS) missing after restart: the session was not restored"
remaining_after=""
for attempt in 1 2 3 4 5; do
  dump_ui "$OUT/ui-3-restored.xml"
  t_read_after="$(now)"
  remaining_after="$(node_text "$OUT/ui-3-restored.xml" "$TAG_REMAINING")"
  [ -z "$(to_seconds "$remaining_after")" ] || break
  remaining_after=""
  sleep 1
done
[ -n "$remaining_after" ] || fail "remaining time node ($TAG_REMAINING) with an mm:ss text not found after restart"
status_after="$(node_text "$OUT/ui-3-restored.xml" "$TAG_STATUS")"
if has_node "$OUT/ui-3-restored.xml" "$TAG_START"; then
  fail "the Start button is shown after restart: the session was reset to idle"
fi
[ "$status_after" = "$RUNNING_TEXT" ] \
  || fail "status text after restart is '$status_after', expected the running text '$RUNNING_TEXT' (not paused)"
if ! has_node "$OUT/ui-3-restored.xml" "$TAG_CANCEL" || ! has_node "$OUT/ui-3-restored.xml" "$TAG_PAUSE"; then
  fail "cancel and pause controls missing after restart (a running session shows both)"
fi
if has_node "$OUT/ui-3-restored.xml" "$TAG_RESUME"; then
  fail "a resume control is shown after restart: the session is paused"
fi

sec_before="$(to_seconds "$remaining_before")"
sec_after="$(to_seconds "$remaining_after")"
wall="$(awk -v a="$t_read_before" -v b="$t_read_after" 'BEGIN { printf "%.1f", b - a }')"
drop="$((sec_before - sec_after))"
log "remaining before kill: $remaining_before (${sec_before}s), after restore: $remaining_after (${sec_after}s)"
log "drop: ${drop}s, wall time between the two reads: ${wall}s, tolerance: ${TOLERANCE_SECONDS}s"
[ "$drop" -ge 0 ] || fail "remaining time went up after restore ($remaining_before to $remaining_after)"
if ! awk -v d="$drop" -v w="$wall" -v t="$TOLERANCE_SECONDS" 'BEGIN { exit !(d <= w + t) }'; then
  fail "remaining time dropped by ${drop}s, more than the ${wall}s wall time plus ${TOLERANCE_SECONDS}s tolerance"
fi
adb exec-out screencap -p > "$OUT/screenshot-2-restored.png"
log "OK: session restored after process death in the $LABEL (running text, no Start control, remaining time consistent)"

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
log "Process death smoke check passed ($LABEL)."
