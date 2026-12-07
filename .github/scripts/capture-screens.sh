#!/usr/bin/env bash
# Visual evidence capture. Runs against an already booted emulator.
#
# Usage: capture-screens.sh <apk> <label> <outdir>
#
# Installs the APK, then for each configuration takes a screenshot of the idle Focus screen and of a
# running session, and finally records a completed one minute session as a video. Files are named
# <label>-<config>-<state>.png and <label>-completed.mp4 in <outdir>.
#
# The script only relies on test tags that exist in older builds too: focus_start, focus_cancel,
# focus_cancel_confirm, focus_session_status and the presets focus_preset_*. The completed screen is
# recognised by the tag focus_done or by the text "Session complete".
#
# A failed capture for one configuration is written to manifest.txt and the script continues. It
# exits non-zero only when no screenshot at all was produced, or when the arguments are wrong.
set -euo pipefail

if [ "$#" -ne 3 ]; then
  echo "usage: $0 <apk> <label> <outdir>" >&2
  exit 2
fi
APK="$1"
LABEL="$2"
OUT="$3"
[ -f "$APK" ] || { echo "FAIL: APK not found: $APK" >&2; exit 2; }

PACKAGE="org.synchz.focusgarden"
ACTIVITY="${PACKAGE}/.MainActivity"
TAG_START="focus_start"
TAG_STATUS="focus_session_status"
TAG_CANCEL="focus_cancel"
TAG_CONFIRM="focus_cancel_confirm"
TAG_DONE="focus_done"
TAG_PRESET_ONE_MINUTE="focus_preset_MINUTES_1"
DONE_TEXT="Session complete"
POLL_SECONDS=100
FALLBACK_WAIT_SECONDS=70

mkdir -p "$OUT"
WORK="$(mktemp -d)"
LOG="$OUT/$LABEL-capture.log"
: > "$LOG"
RESULTS=()
SHOTS=0

log() { echo "$*" | tee -a "$LOG"; }

reset_device() {
  adb shell settings put system font_scale 1.0 || true
  adb shell settings put system user_rotation 0 || true
  adb shell cmd uimode night no || true
}
trap reset_device EXIT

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
  return 1
}

# Prints "x y" for the centre of the node whose resource-id is $2 in dump $1, or nothing.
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

# Succeeds when some node in dump $1 has text containing $2.
has_text() {
  python3 - "$1" "$2" <<'PY'
import sys
import xml.etree.ElementTree as ET
path, needle = sys.argv[1], sys.argv[2]
try:
    root = ET.parse(path).getroot()
except (ET.ParseError, OSError):
    sys.exit(1)
sys.exit(0 if any(needle in (n.get("text") or "") for n in root.iter("node")) else 1)
PY
}

has_node() { [ -n "$(node_center "$1" "$2")" ]; }

# Waits up to $3 seconds for resource-id $2 to appear. Leaves the latest dump in $1.
wait_for_node() {
  local dump="$1" rid="$2" seconds="${3:-20}" i
  for ((i = 0; i < seconds; i++)); do
    if dump_ui "$dump" && has_node "$dump" "$rid"; then return 0; fi
    sleep 1
  done
  return 1
}

# Taps the node with resource-id $2 found in dump $1.
tap_node() {
  local center
  center="$(node_center "$1" "$2")"
  if [ -z "$center" ]; then log "no node with resource-id $2 to tap"; return 1; fi
  log "tap $2 at $center"
  # shellcheck disable=SC2086
  adb shell input tap $center
}

screenshot() {
  local name="$1"
  if adb exec-out screencap -p > "$OUT/$LABEL-$name.png" && [ -s "$OUT/$LABEL-$name.png" ]; then
    SHOTS=$((SHOTS + 1))
    return 0
  fi
  rm -f "$OUT/$LABEL-$name.png"
  return 1
}

# Starts from a clean app state and the Focus screen on top.
fresh_app() {
  adb shell am force-stop "$PACKAGE"
  adb shell pm clear "$PACKAGE" >/dev/null
  adb shell am start -W -n "$ACTIVITY" >/dev/null
}

# Cancels a running session through the dialog. Best effort; the next configuration clears data anyway.
cancel_session() {
  local dump="$WORK/cancel.xml"
  wait_for_node "$dump" "$TAG_CANCEL" 5 || return 1
  tap_node "$dump" "$TAG_CANCEL" || return 1
  wait_for_node "$dump" "$TAG_CONFIRM" 10 || return 1
  tap_node "$dump" "$TAG_CONFIRM" || return 1
  wait_for_node "$dump" "$TAG_START" 10
}

# capture_config <name>: idle and running screenshots in the current device settings.
capture_config() {
  local name="$1" dump="$WORK/$1.xml" ok=1
  fresh_app
  if ! wait_for_node "$dump" "$TAG_START" 30; then
    RESULTS+=("$name: FAILED (start control $TAG_START not found)")
    return 0
  fi
  sleep 1
  screenshot "$name-idle" || { ok=0; RESULTS+=("$name idle: FAILED (screencap)"); }
  if tap_node "$dump" "$TAG_START" && wait_for_node "$dump" "$TAG_STATUS" 20; then
    sleep 1
    screenshot "$name-running" || { ok=0; RESULTS+=("$name running: FAILED (screencap)"); }
    cancel_session || log "NOTE: could not cancel through the dialog in $name"
  else
    ok=0
    RESULTS+=("$name running: FAILED (session did not start)")
  fi
  [ "$ok" -eq 0 ] || RESULTS+=("$name: ok (idle and running)")
}

# ---- run ----

adb shell pm clear "$PACKAGE" >/dev/null 2>&1 || true
adb install -r "$APK" >/dev/null
log "installed $APK as $LABEL"
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 0
adb shell cmd uimode night no
adb shell settings put system font_scale 1.0

capture_config light

adb shell cmd uimode night yes
capture_config dark
adb shell cmd uimode night no

adb shell settings put system font_scale 2.0
capture_config font2
adb shell settings put system user_rotation 1
sleep 2
capture_config font2-landscape
reset_device
sleep 2

# Recording of a completed session.
VIDEO="$LABEL-completed.mp4"
fresh_app
if wait_for_node "$WORK/rec.xml" "$TAG_START" 30; then
  adb shell rm -f "/sdcard/$VIDEO"
  adb shell screenrecord --time-limit 90 --size 540x1170 "/sdcard/$VIDEO" &
  REC_PID=$!
  sleep 2
  tap_node "$WORK/rec.xml" "$TAG_PRESET_ONE_MINUTE" || log "NOTE: 1 minute preset not found, using the default preset"
  sleep 1
  dump_ui "$WORK/rec.xml" || true
  if tap_node "$WORK/rec.xml" "$TAG_START"; then
    done_seen=0
    for ((i = 0; i < POLL_SECONDS; i++)); do
      if dump_ui "$WORK/rec-poll.xml" && { has_node "$WORK/rec-poll.xml" "$TAG_DONE" || has_text "$WORK/rec-poll.xml" "$DONE_TEXT"; }; then
        done_seen=1
        break
      fi
      sleep 1
    done
    if [ "$done_seen" -eq 0 ]; then
      log "completed state not detected in ${POLL_SECONDS}s; waiting ${FALLBACK_WAIT_SECONDS}s"
      sleep "$FALLBACK_WAIT_SECONDS"
    fi
    sleep 3
    adb shell pkill -2 screenrecord || true
    wait "$REC_PID" || true
    sleep 2
    if adb pull "/sdcard/$VIDEO" "$OUT/$VIDEO" >/dev/null 2>&1 && [ -s "$OUT/$VIDEO" ]; then
      if [ "$done_seen" -eq 1 ]; then
        RESULTS+=("completed recording: ok (completed state detected)")
      else
        RESULTS+=("completed recording: ok (completed state not detected, fixed wait used)")
      fi
    else
      rm -f "$OUT/$VIDEO"
      RESULTS+=("completed recording: FAILED (could not pull the video)")
    fi
  else
    adb shell pkill -2 screenrecord || true
    wait "$REC_PID" || true
    RESULTS+=("completed recording: FAILED (session did not start)")
  fi
else
  RESULTS+=("completed recording: FAILED (start control $TAG_START not found)")
fi

{
  echo "label: $LABEL"
  echo "apk: $(basename "$APK")"
  echo "apk sha256: $(sha256sum "$APK" | cut -d' ' -f1)"
  echo "emulator API level: $(adb shell getprop ro.build.version.sdk | tr -d '\r')"
  echo "date (UTC): $(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "configurations: light, dark, font2 (font scale 2.0, light), font2-landscape (font scale 2.0, landscape)"
  echo "screenshots produced: $SHOTS"
  echo "results:"
  for r in "${RESULTS[@]}"; do echo "  - $r"; done
} > "$OUT/manifest.txt"
cat "$OUT/manifest.txt"

if [ "$SHOTS" -eq 0 ]; then
  echo "FAIL: no screenshot was produced for $LABEL" >&2
  exit 1
fi
