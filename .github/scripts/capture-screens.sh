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
# A failed capture for one configuration is written to manifest.txt and the script continues. Each
# screenshot is also checked against the orientation the configuration asks for (landscape wider than
# tall, portrait taller than wide) and the manifest lists its pixel size. A configuration whose
# screenshot has the wrong orientation is marked FAILED, never ok. The script exits non-zero only when
# no screenshot at all was produced, or when the arguments are wrong.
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
  adb shell wm user-rotation free >/dev/null 2>&1 || adb shell cmd window user-rotation free >/dev/null 2>&1 || true
  adb shell settings put system accelerometer_rotation 1 || true
  adb shell settings put system user_rotation 0 || true
  adb shell cmd uimode night no || true
}
trap reset_device EXIT

# Runs an adb shell command and succeeds only when it exits 0 and prints no error text.
try_shell() {
  local out
  out="$(adb shell "$@" 2>&1)" || return 1
  if echo "$out" | grep -qiE 'error|unknown|exception|usage'; then return 1; fi
  return 0
}

# set_rotation <0|1>: locks the display to portrait (0) or landscape (1). Tries wm, then cmd window,
# then plain settings.
set_rotation() {
  local r="$1"
  if try_shell wm user-rotation lock "$r"; then
    log "rotation locked to $r with wm"
  elif try_shell cmd window user-rotation lock "$r"; then
    log "rotation locked to $r with cmd window"
  else
    log "NOTE: wm and cmd window rotation failed, using settings"
    adb shell settings put system accelerometer_rotation 0 || true
    adb shell settings put system user_rotation "$r" || true
  fi
}

# Prints "width height" of the root node of UI dump $1, or nothing.
dump_size() {
  python3 -I - "$1" <<'PY'
import re, sys
import xml.etree.ElementTree as ET
try:
    root = ET.parse(sys.argv[1]).getroot()
except (ET.ParseError, OSError):
    sys.exit(0)
for node in root.iter("node"):
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
    if m:
        x1, y1, x2, y2 = map(int, m.groups())
        print(x2 - x1, y2 - y1)
        break
PY
}

# wait_orientation <portrait|landscape> [seconds]: polls until the display has that orientation, using
# the UI dump root bounds or dumpsys mCurrentRotation. Fails after the timeout (default 15 s).
wait_orientation() {
  local want="$1" seconds="${2:-15}" i size w h rot
  for ((i = 0; i < seconds; i++)); do
    size=""
    if dump_ui "$WORK/orient.xml"; then size="$(dump_size "$WORK/orient.xml")"; fi
    if [ -n "$size" ]; then
      read -r w h <<< "$size"
      if [ "$want" = landscape ] && [ "$w" -gt "$h" ]; then return 0; fi
      if [ "$want" = portrait ] && [ "$h" -gt "$w" ]; then return 0; fi
    else
      rot="$(adb shell dumpsys window displays 2>/dev/null | grep -io 'mCurrentRotation=[A-Za-z_0-9]*' | head -1 || true)"
      case "$want:${rot#*=}" in
        landscape:1 | landscape:3 | landscape:ROTATION_90 | landscape:ROTATION_270) return 0 ;;
        portrait:0 | portrait:2 | portrait:ROTATION_0 | portrait:ROTATION_180) return 0 ;;
      esac
    fi
    sleep 1
  done
  log "NOTE: display did not become $want within ${seconds}s (${size:-no dump size}, ${rot:-no rotation info})"
  return 1
}

# Prints "width height" of PNG $1 read from its IHDR chunk, or nothing when it is not a PNG.
png_size() {
  python3 -I - "$1" <<'PY'
import struct, sys
try:
    with open(sys.argv[1], "rb") as f:
        head = f.read(24)
except OSError:
    sys.exit(0)
if len(head) == 24 and head[:8] == b"\x89PNG\r\n\x1a\n" and head[12:16] == b"IHDR":
    print(*struct.unpack(">II", head[16:24]))
PY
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

# check_shot <name> <orientation> <shot-name>: records the pixel size of the screenshot in SIZES and
# succeeds only when its orientation matches. Sets BAD_REASON on failure.
check_shot() {
  local name="$1" want="$2" shot="$3" size w h
  size="$(png_size "$OUT/$LABEL-$shot.png")"
  if [ -z "$size" ]; then
    BAD_REASON="could not read the PNG size"
    return 1
  fi
  read -r w h <<< "$size"
  SIZES+=("$shot ${w}x${h}")
  if [ "$want" = landscape ] && [ "$w" -le "$h" ]; then BAD_REASON="screenshot is portrait"; return 1; fi
  if [ "$want" = portrait ] && [ "$h" -le "$w" ]; then BAD_REASON="screenshot is landscape"; return 1; fi
  return 0
}

# capture_config <name> <portrait|landscape>: idle and running screenshots in the current device settings.
capture_config() {
  local name="$1" want="$2" dump="$WORK/$1.xml" ok=1 reason=""
  SIZES=()
  BAD_REASON=""
  fresh_app
  wait_orientation "$want" 15 || true
  if ! wait_for_node "$dump" "$TAG_START" 30; then
    RESULTS+=("$name: FAILED (start control $TAG_START not found)")
    return 0
  fi
  sleep 1
  if screenshot "$name-idle"; then
    check_shot "$name" "$want" "$name-idle" || { ok=0; reason="$BAD_REASON"; }
  else
    ok=0
    RESULTS+=("$name idle: FAILED (screencap)")
  fi
  if tap_node "$dump" "$TAG_START" && wait_for_node "$dump" "$TAG_STATUS" 20; then
    sleep 1
    if screenshot "$name-running"; then
      check_shot "$name" "$want" "$name-running" || { ok=0; reason="$BAD_REASON"; }
    else
      ok=0
      RESULTS+=("$name running: FAILED (screencap)")
    fi
    cancel_session || log "NOTE: could not cancel through the dialog in $name"
  else
    ok=0
    RESULTS+=("$name running: FAILED (session did not start)")
  fi
  if [ -n "$reason" ]; then
    RESULTS+=("$name: FAILED ($reason; $want expected; ${SIZES[*]:-no sizes})")
  elif [ "$ok" -eq 1 ]; then
    RESULTS+=("$name: ok ($want, ${SIZES[*]})")
  fi
}

# ---- run ----

adb shell pm clear "$PACKAGE" >/dev/null 2>&1 || true
adb install -r "$APK" >/dev/null
log "installed $APK as $LABEL"
set_rotation 0
adb shell cmd uimode night no
adb shell settings put system font_scale 1.0

capture_config light portrait

adb shell cmd uimode night yes
capture_config dark portrait
adb shell cmd uimode night no

adb shell settings put system font_scale 2.0
capture_config font2 portrait
set_rotation 1
wait_orientation landscape 15 || true
capture_config font2-landscape landscape
reset_device
wait_orientation portrait 15 || true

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
  echo "each configuration is checked: portrait must be taller than wide, landscape wider than tall"
  echo "results:"
  for r in "${RESULTS[@]}"; do echo "  - $r"; done
} > "$OUT/manifest.txt"
cat "$OUT/manifest.txt"

if [ "$SHOTS" -eq 0 ]; then
  echo "FAIL: no screenshot was produced for $LABEL" >&2
  exit 1
fi
