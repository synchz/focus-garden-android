#!/usr/bin/env bash
# Visual evidence capture. Runs against an already booted emulator.
#
# Usage: capture-screens.sh <apk> <label> <outdir>
#
# Installs the APK, then for each configuration takes a screenshot of the idle Focus screen and of a
# running session, and finally records a completed one minute session twice as a video: once with
# animations on (<label>-completed-animated.mp4) and once with animator_duration_scale 0, the reduced
# motion path (<label>-completed-reduced-motion.mp4). Screenshots are named
# <label>-<config>-<state>.png and are taken with animations off. The manifest says per file which
# animation mode it shows. The animation scales are set to 0 again at the end and in the exit trap.
#
# Display settings (font scale, night mode) are read back after setting them and the read-back values
# are written to the manifest. A configuration whose settings do not match is marked FAILED.
#
# The script only relies on test tags that exist in older builds too: focus_start, focus_cancel,
# focus_cancel_confirm, focus_session_status and the presets focus_preset_*. The completed screen is
# recognised by the tag focus_done or by the text "Session complete".
#
# Rotation is attempted up to 3 times. When the Start control is not on screen (for example at a font
# scale of 2.0) up to 3 scroll gestures are tried before giving up.
#
# When the Start control or an orientation is not reached, diagnostics are written to
# <label>-diag-<tag>.txt and .png (focused window, resumed activity, filtered logcat, head of the last UI
# dump, screenshot) and named in the manifest. When the app is not the focused window, BACK is pressed
# and the activity restarted, at most 3 rounds. recover_foreground returns non-zero when the app is still
# not focused after those rounds, and the configuration is then marked FAILED. When the focused window
# cannot be read (dumpsys window fails, times out after its retry or prints no mCurrentFocus line),
# recover_foreground fails closed at once, without BACK or a restart: the configuration is FAILED and a
# recording a WARNING, naming the unreadable focus as an infrastructure verification failure. The same
# applies to the read after tapping "Close app" on another package's dialog: no force-stop of that
# package and no restart.
#
# An ANR or crash dialog of the app itself ("Not Responding" or "Application Error" naming
# org.synchz.focusgarden) is an app fault, never a recovery: diagnostics are collected, the current
# configuration is marked FAILED (no screenshots for it) and the app is only force-stopped afterwards as
# cleanup. ANR or crash dialogs of other packages (System UI, the launcher) are still dismissed (tap
# "Close app", else force-stop that package) and the capture continues.
#
# A failed capture for one configuration is written to manifest.txt and the script continues. Each
# screenshot is also checked against the orientation the configuration asks for (landscape wider than
# tall, portrait taller than wide) and the manifest lists its pixel size. A configuration whose
# screenshot has the wrong orientation, whose app showed its own ANR or crash dialog, or whose app could
# not be brought to the foreground is marked FAILED, never ok. The script exits non-zero only when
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
RECORD_TIME_LIMIT=180
ANIM_FILES=()
SETTING_NOTE=""
SETTING_BAD=""
SCROLLS=0
LAST_DUMP=""
DIAG_FILES=""
APP_FAULT=""
FOCUS_FAIL=""
FOCUS_UNREADABLE=""
FOCUS_LINE=""
FOCUS_CAUSE=""
FRESH_FAIL=""
FRESH_DIAG=""

mkdir -p "$OUT"
WORK="$(mktemp -d)"
LOG="$OUT/$LABEL-capture.log"
: > "$LOG"
RESULTS=()
SHOTS=0

log() { echo "$*" | tee -a "$LOG"; }

# Every adb call is bounded: the emulator sometimes stops answering adb and uiautomator for many minutes,
# and an unbounded call then hangs the job until the CI job limit cancels it. "timeout -k" sends SIGTERM
# at the limit and SIGKILL after the grace period, so a call that ignores SIGTERM ends too: the wrapper
# then sees exit 137 instead of 124 and treats both as a timeout. A timeout is logged as a NOTE (with the
# raw exit code) and returns 124, so the caller's error path applies.
# Only read-only calls are retried, once: those listed in adb_read_only (an allowlist, so a call that is
# not listed is never retried). A call that changes device or app state ("input tap", "input swipe",
# "input keyevent", "input text", "am force-stop", "am start", "pm clear", "settings put", "wm" or
# "cmd window" user-rotation, "cmd uimode night yes|no", "install", "rm", "screenrecord", "pkill") may
# still have run on the device after it timed out, so a retry could tap twice, start the activity again
# or clear the app again behind the caller's back. Its first timeout returns 124 at once. (fresh_app
# itself starts a timed out "am start -W" once more after a force-stop, unless the app shows its own ANR
# or crash dialog or the focused window cannot be read; see there.)
# CAPTURE_ADB_TIMEOUT and CAPTURE_ADB_KILL_AFTER override the per call limit and the kill grace period
# (seconds; defaults 60 and 10), so the self test (test-capture-screens.sh) can run with short limits.
# ADB_RETRIES=0 turns the retry off for read-only calls too (cleanup, the screenrecord call).
# stdout of each attempt goes to a temp file and is passed on only for an attempt that did not time
# out, so a retried "adb exec-out screencap -p > file" never leaves the bytes of two attempts in one file.
# stderr is passed through as it is. NOTE lines go to the capture log and to the script's own stderr
# (fd 3), never to the call's stdout.
ADB_CALL_TIMEOUT="${CAPTURE_ADB_TIMEOUT:-60}"
ADB_KILL_AFTER="${CAPTURE_ADB_KILL_AFTER:-10}"
ADB_RETRIES=1
exec 3>&2
# adb_read_only <adb args>: succeeds only for the read-only calls that may be retried. "wm size" and
# "cmd uimode night" count only without a value (a value would set it); "uiautomator dump" writes only
# its own dump file, which the next dump overwrites.
adb_read_only() {
  case "${1:-}" in
    exec-out) [ "${2:-}" = screencap ] ;;
    pull) return 0 ;;
    logcat) [ "${2:-}" = -d ] ;;
    shell)
      case "${2:-}" in
        dumpsys | getprop | cat) return 0 ;;
        uiautomator) [ "${3:-}" = dump ] ;;
        settings) [ "${3:-}" = get ] ;;
        wm) [ "${3:-}" = size ] && [ "$#" -eq 3 ] ;;
        cmd) [ "${3:-} ${4:-}" = "uimode night" ] && [ "$#" -eq 4 ] ;;
        *) return 1 ;;
      esac ;;
    *) return 1 ;;
  esac
}
adb_bounded() {
  local limit="$1" attempt=0 rc out retries=0
  shift
  if adb_read_only "$@"; then retries="$ADB_RETRIES"; fi
  while :; do
    out="$(mktemp "$WORK/adb-out.XXXXXX")"
    rc=0
    timeout -k "$ADB_KILL_AFTER" "$limit" adb "$@" > "$out" || rc=$?
    if [ "$rc" -ne 124 ] && [ "$rc" -ne 137 ]; then
      cat "$out"
      rm -f "$out"
      return "$rc"
    fi
    rm -f "$out"
    echo "NOTE: adb $* timed out after ${limit}s (attempt $((attempt + 1)), exit $rc)" | tee -a "$LOG" >&3
    if [ "$attempt" -ge "$retries" ]; then
      return 124
    fi
    attempt=$((attempt + 1))
  done
}
adb() { adb_bounded "$ADB_CALL_TIMEOUT" "$@"; }

reset_device() {
  # Cleanup must not hang either: shorter limit and no retry.
  local ADB_CALL_TIMEOUT=20 ADB_RETRIES=0
  adb shell settings put system font_scale 1.0 || true
  adb shell wm user-rotation free >/dev/null 2>&1 || adb shell cmd window user-rotation free >/dev/null 2>&1 || true
  adb shell settings put system accelerometer_rotation 1 || true
  adb shell settings put system user_rotation 0 || true
  adb shell cmd uimode night no || true
  set_anim 0
}
trap reset_device EXIT

# set_anim <scale>: sets the three global animation scales. The emulator runner turns them off for the
# whole job, so callers put them back to 0 afterwards.
set_anim() {
  local s="$1" k
  for k in animator_duration_scale transition_animation_scale window_animation_scale; do
    adb shell settings put global "$k" "$s" || true
  done
}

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

# ensure_orientation <portrait|landscape>: portrait waits up to 15 s. Landscape makes up to 3 attempts,
# each toggling wm user-rotation free then lock 1, bringing the app to the foreground and waiting up to
# 15 s. Returns 1 when the orientation was not reached.
ensure_orientation() {
  local want="$1" attempt
  if [ "$want" = portrait ]; then wait_orientation portrait 15; return; fi
  for attempt in 1 2 3; do
    adb shell wm user-rotation free >/dev/null 2>&1 || adb shell cmd window user-rotation free >/dev/null 2>&1 || true
    sleep 1
    set_rotation 1
    adb shell am start -n "$ACTIVITY" >/dev/null 2>&1 || true
    if wait_orientation landscape 15; then
      log "landscape reached on attempt $attempt"
      return 0
    fi
    # An app ANR or crash, or a focused window that cannot be read, is not a rotation problem: stop retrying.
    if [ -n "$APP_FAULT" ] || [ -n "$FOCUS_UNREADABLE" ]; then return 1; fi
    log "NOTE: landscape attempt $attempt of 3 failed"
  done
  return 1
}

# display_size: prints "width height" of the display as it is drawn now, from a screencap PNG header.
# Unlike wm size (the natural size) it follows rotation. Never read this from a UI dump node: a system
# dialog is a node too (an ANR dialog measured 1024x506).
display_size() {
  local png="$WORK/orient.png"
  adb exec-out screencap -p > "$png" 2>/dev/null || true
  png_size "$png"
}

# wait_orientation <portrait|landscape> [seconds]: polls until the display has that orientation, using
# the screencap size (the drawn display), then dumpsys mCurrentRotation combined with wm size. Clears a
# system dialog first and again every 5 s. Fails after the timeout (default 15 s).
wait_orientation() {
  local want="$1" seconds="${2:-15}" i size="" w h rot="" pw ph nat_land
  for ((i = 0; i < seconds; i++)); do
    if [ $((i % 5)) -eq 0 ]; then recover_foreground || return 1; fi
    size="$(display_size)"
    if [ -n "$size" ]; then
      read -r w h <<< "$size"
      if [ "$want" = landscape ] && [ "$w" -gt "$h" ]; then return 0; fi
      if [ "$want" = portrait ] && [ "$h" -gt "$w" ]; then return 0; fi
    else
      rot="$(adb shell dumpsys window displays 2>/dev/null | grep -io 'mCurrentRotation=[A-Za-z_0-9]*' | head -1 || true)"
      rot="${rot#*=}"
      nat_land=0
      size="$(physical_size)"
      if [ -n "$size" ]; then read -r pw ph <<< "$size"; if [ "$pw" -gt "$ph" ]; then nat_land=1; fi; fi
      case "$rot" in
        1 | 3 | ROTATION_90 | ROTATION_270) rot=odd ;;
        0 | 2 | ROTATION_0 | ROTATION_180) rot=even ;;
        *) rot="" ;;
      esac
      if [ -n "$rot" ]; then
        # Landscape when an odd rotation turns a natural portrait panel, or an even one leaves a natural landscape one.
        if { [ "$rot" = odd ] && [ "$nat_land" = 0 ]; } || { [ "$rot" = even ] && [ "$nat_land" = 1 ]; }; then
          [ "$want" = landscape ] && return 0
        else
          [ "$want" = portrait ] && return 0
        fi
      fi
    fi
    sleep 1
  done
  log "NOTE: display did not become $want within ${seconds}s (screencap ${size:-none}, rotation ${rot:-no rotation info})"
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
      LAST_DUMP="$target"
      return 0
    fi
    sleep 1
  done
  return 1
}

# Prints "x y" for the centre of the node whose resource-id is $2 in dump $1, or nothing.
node_center() {
  python3 -I - "$1" "$2" <<'PY'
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
  python3 -I - "$1" "$2" <<'PY'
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

# Prints "width height" of the physical display from wm size (the last NxM printed, so an override wins).
physical_size() {
  adb shell wm size 2>/dev/null | tr -d '\r' | grep -oE '[0-9]+x[0-9]+' | tail -1 | tr 'x' ' ' || true
}

# scroll_up <portrait|landscape>: one swipe up in the middle of the screen (right half in landscape).
scroll_up() {
  local want="$1" size pw ph w h x y1 y2
  size="$(physical_size)"
  [ -n "$size" ] || { log "NOTE: wm size unavailable, cannot scroll"; return 1; }
  read -r pw ph <<< "$size"
  if [ "$want" = landscape ]; then
    w=$(( pw > ph ? pw : ph )); h=$(( pw > ph ? ph : pw )); x=$((w * 3 / 4))
  else
    w=$(( pw < ph ? pw : ph )); h=$(( pw < ph ? ph : pw )); x=$((w / 2))
  fi
  y1=$((h * 3 / 4))
  y2=$((h / 4))
  log "scroll gesture: swipe $x $y1 $x $y2"
  adb shell input swipe "$x" "$y1" "$x" "$y2" 400
}

# collect_diag <tag>: writes $LABEL-diag-<tag>.txt (the recorded failure reason: APP_FAULT, FOCUS_FAIL or
# FRESH_FAIL with the failed command; focused window, resumed activity, filtered logcat, head of the
# latest UI dump) and $LABEL-diag-<tag>.png. Every command is tolerant. Sets DIAG_FILES to
# the names of the files that exist, for the manifest.
collect_diag() {
  local tag="$1" txt png
  txt="$OUT/$LABEL-diag-$tag.txt"
  png="$OUT/$LABEL-diag-$tag.png"
  {
    echo "== failure reason: ${APP_FAULT:-${FOCUS_FAIL:-${FRESH_FAIL:-none recorded}}}"
    echo "== dumpsys window (mCurrentFocus, mFocusedApp)"
    adb shell dumpsys window 2>&1 | grep -E 'mCurrentFocus|mFocusedApp' || true
    echo "== dumpsys activity activities (mResumedActivity, topResumedActivity)"
    adb shell dumpsys activity activities 2>&1 | grep -E 'mResumedActivity|topResumedActivity' || true
    echo "== logcat (filtered, last 80 lines)"
    adb logcat -d -b main,crash,system -t 400 2>&1 \
      | grep -E 'ANR|FATAL EXCEPTION|isn.t responding|has stopped|AndroidRuntime|org.synchz' \
      | tail -n 80 || true
    echo "== latest UI dump (${LAST_DUMP:-none}), first 40 lines"
    if [ -n "$LAST_DUMP" ] && [ -f "$LAST_DUMP" ]; then head -n 40 "$LAST_DUMP" || true; fi
  } > "$txt" 2>&1 || true
  adb exec-out screencap -p > "$png" 2>/dev/null || true
  [ -s "$png" ] || rm -f "$png"
  DIAG_FILES="$(basename "$txt")"
  if [ -f "$png" ]; then DIAG_FILES="$DIAG_FILES $(basename "$png")"; fi
  log "diagnostics written: $DIAG_FILES"
  return 0
}

# dialog_package <focus line>: prints the package named after the colon in "Application Not Responding:
# <package>}" or "Application Error: <package>}", or nothing.
dialog_package() {
  echo "$1" | sed -n -E 's/.*(Not Responding|Application Error): *([A-Za-z0-9_.]+).*/\2/p' | head -1
}

# dismiss_system_dialog <focus line>: clears an ANR or crash dialog of another package. Taps "Close app"
# (aerr_close) from a fresh UI dump, then reads the focused window again with read_focus. That read has
# three outcomes: the dialog is confirmed dismissed (any other focus, including "mCurrentFocus=null",
# which means no window has focus): returns 0; the dialog is confirmed still present: force-stops the
# package the dialog names, as when the tap is not possible, and returns 0; the read is unavailable
# (see read_focus): the state is unknown, so it sets FOCUS_FAIL to an infrastructure verification
# failure naming the cause, sets FOCUS_UNREADABLE, logs an ERROR and returns 1 at once, without a
# force-stop. Its callers then return without starting the activity, and collect diagnostics once as
# for an unreadable read in recover_foreground. When the dialog names the app itself ($PACKAGE) it is an
# app fault: collects diagnostics, sets APP_FAULT and returns 1 without touching the app.
dismiss_system_dialog() {
  local focus="$1" dump="$WORK/dialog.xml" pkg
  pkg="$(dialog_package "$focus")"
  if [ "$pkg" = "$PACKAGE" ]; then
    log "ERROR: $PACKAGE shows its own ANR or crash dialog (${focus})"
    # Set before collect_diag, so the diagnostics name the fault as the failure reason.
    APP_FAULT="app ANR or crash dialog"
    collect_diag "app-fault"
    return 1
  fi
  if dump_ui "$dump" && has_node "$dump" android:id/aerr_close; then
    log "NOTE: dismissing system dialog (${pkg:-unknown package}) by tapping aerr_close"
    tap_node "$dump" android:id/aerr_close || true
    sleep 2
    if ! read_focus; then
      FOCUS_FAIL="focused window unreadable after tapping Close app on a system dialog ($FOCUS_CAUSE)"
      FOCUS_UNREADABLE=1
      log "ERROR: $FOCUS_FAIL; not force-stopping ${pkg:-the dialog package} and not starting the activity"
      return 1
    fi
    case "$FOCUS_LINE" in
      *"Not Responding"* | *"Application Error"*) ;;
      *) return 0 ;;
    esac
    log "NOTE: dialog still showing after tapping aerr_close"
  fi
  if [ -n "$pkg" ]; then
    log "NOTE: force-stopping $pkg to clear its dialog"
    adb shell am force-stop "$pkg" || true
    sleep 1
  else
    log "NOTE: system dialog without a known package, cannot force-stop"
  fi
  return 0
}

# read_focus: reads the focused window with dumpsys window (read-only, so the wrapper retries a timeout
# once). Returns 0 and sets FOCUS_LINE to the first mCurrentFocus line when the read is available.
# Returns 1 and sets FOCUS_CAUSE when it is not: the dumpsys call exited non-zero (including a timeout,
# 124, or 137 reported as 124, still failing after the wrapper's one retry), or its output has no
# mCurrentFocus line at all (an empty or broken dumpsys). An unavailable read means the state is
# unknown, not healthy. A successful read whose line is "mCurrentFocus=null" is an answer: no window has
# focus. stderr of the dumpsys call goes to a file, never into the focus text, and is logged on failure.
read_focus() {
  local werr="$WORK/dumpsys-window.err" wout wrc=0
  FOCUS_LINE=""
  FOCUS_CAUSE=""
  wout="$(adb shell dumpsys window 2> "$werr")" || wrc=$?
  FOCUS_LINE="$(printf '%s\n' "$wout" | grep mCurrentFocus | head -1 || true)"
  if [ "$wrc" -ne 0 ]; then
    FOCUS_CAUSE="dumpsys window exit $wrc"
  elif [ -z "$FOCUS_LINE" ]; then
    FOCUS_CAUSE="dumpsys window exit 0 with no mCurrentFocus line"
  else
    return 0
  fi
  if [ -s "$werr" ]; then log "NOTE: dumpsys window stderr: $(tr -d '\r' < "$werr" | tr '\n' ' ' | head -c 200)"; fi
  return 1
}

# recover_foreground: returns 0 only when the focused window is the app and not an ANR or crash dialog.
# For an ANR or crash dialog of another package it dismisses the dialog (see dismiss_system_dialog) and
# starts the activity again. For the app's own dialog it returns 1 at once (APP_FAULT is set) and does
# not start the app. For other windows, including "mCurrentFocus=null" (no window has focus), it presses
# BACK and starts the activity. BACK does not close an ANR dialog, so it is only pressed for other
# windows. Waits 3 s per round, at most 3 rounds; returns 1 (and sets FOCUS_FAIL) when the app is still
# not focused after them.
# It fails closed when the focused window cannot be read (see read_focus), in a round or after the last
# one: the state is unknown, and BACK or a new start could hide an app ANR or crash dialog nobody saw.
# It then sets FOCUS_FAIL to an infrastructure verification failure naming the cause, sets
# FOCUS_UNREADABLE, logs an ERROR and returns 1 without pressing BACK and without starting the activity.
# The same holds when the read after tapping Close app on another package's dialog is unavailable:
# dismiss_system_dialog returns 1 with FOCUS_UNREADABLE set, and recover_foreground returns 1 before its
# am start, in a round and after the last one.
# It does not collect diagnostics itself: its callers do, once (config_failed, record_completed, the final
# portrait wait), and the diagnostics name FOCUS_FAIL as the failure reason.
recover_foreground() {
  local n focus
  for n in 1 2 3; do
    if ! read_focus; then recover_focus_unreadable; return 1; fi
    focus="$FOCUS_LINE"
    case "$focus" in
      *"Not Responding"* | *"Application Error"*)
        dismiss_system_dialog "$focus" || return 1 ;;
      *"$PACKAGE"*) return 0 ;;
      *)
        log "NOTE: app is not the focused window (${focus:-no focus info}); BACK and restart, round $n of 3"
        adb shell input keyevent KEYCODE_BACK || true ;;
    esac
    adb shell am start -n "$ACTIVITY" >/dev/null 2>&1 || true
    sleep 3
  done
  if ! read_focus; then recover_focus_unreadable; return 1; fi
  focus="$FOCUS_LINE"
  case "$focus" in
    *"Not Responding"* | *"Application Error"*)
      dismiss_system_dialog "$focus" || return 1 ;;
    *"$PACKAGE"*) return 0 ;;
  esac
  log "NOTE: app still not focused after recovery (${focus:-no focus info})"
  FOCUS_FAIL="app still not focused after recovery"
  return 1
}

# recover_focus_unreadable: the fail closed path of recover_foreground (FOCUS_CAUSE comes from read_focus).
recover_focus_unreadable() {
  FOCUS_FAIL="focused window unreadable in recover_foreground ($FOCUS_CAUSE)"
  FOCUS_UNREADABLE=1
  log "ERROR: $FOCUS_FAIL; not pressing BACK and not starting the activity"
}

# find_start <orientation> <dump>: waits for the Start control, then scrolls up to 3 times. Sets
# SCROLLS to the number of gestures used.
find_start() {
  local want="$1" dump="$2" n
  SCROLLS=0
  recover_foreground || return 1
  if wait_for_node "$dump" "$TAG_START" 30; then return 0; fi
  for n in 1 2 3; do
    scroll_up "$want" || return 1
    SCROLLS=$n
    sleep 1
    if dump_ui "$dump" && has_node "$dump" "$TAG_START"; then return 0; fi
  done
  return 1
}

# apply_display <font_scale> <night yes|no>: sets font scale and night mode, reads both back and retries
# once. Sets SETTING_NOTE to the read-back values and SETTING_BAD to a reason when they do not match.
apply_display() {
  local font="$1" night="$2" attempt got_font got_night want_f got_f
  want_f="$(printf '%.2f' "$font")"
  for attempt in 1 2; do
    adb shell settings put system font_scale "$font" || true
    adb shell cmd uimode night "$night" || true
    sleep 1
    got_font="$(adb shell settings get system font_scale 2>/dev/null | tr -d '\r' || true)"
    got_night="$(adb shell cmd uimode night 2>/dev/null | tr -d '\r' | grep -io 'night mode: *[a-z]*' | head -1 | sed 's/.*: *//' | tr 'A-Z' 'a-z' || true)"
    SETTING_NOTE="font_scale=${got_font:-unreadable} night=${got_night:-unreadable}"
    SETTING_BAD=""
    got_f="$(printf '%.2f' "${got_font:-x}" 2>/dev/null || echo bad)"
    if [ "$got_f" != "$want_f" ]; then
      SETTING_BAD="font_scale read back as ${got_font:-unreadable}, expected $font"
    elif [ "$got_night" != "$night" ]; then
      SETTING_BAD="night mode read back as ${got_night:-unreadable}, expected $night"
    fi
    if [ -z "$SETTING_BAD" ]; then return 0; fi
    log "NOTE: attempt $attempt: $SETTING_BAD"
  done
  return 1
}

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
    ANIM_FILES+=("$LABEL-$name.png: animations off (animator_duration_scale 0, reduced motion path)")
    return 0
  fi
  rm -f "$OUT/$LABEL-$name.png"
  return 1
}

# fresh_app <diag tag>: starts from a clean app state and the Focus screen on top. The tag names the
# diagnostics fresh_app collects itself (see FRESH_DIAG below).
# Returns 1 when the app is in an ANR or crash dialog of its own or cannot be brought to the foreground.
# Returns the exit code of the failing command (124 for a timeout, also when the call had to be killed
# with exit 137) when force-stop, pm clear or the activity start (am start -W) fails, and sets FRESH_FAIL
# to which command failed. A timed out am start -W is started once more (see below), so it fails only
# when it fails twice. Callers use "if ! fresh_app",
# which turns set -e off inside the function, so every step checks its result explicitly: otherwise a
# successful am start would hide a pm clear that timed out, and the evidence would look valid for an
# app whose data was not cleared. pm clear and am start -W can exit 0 while printing a failure
# ("Failed", "Error: ...", "Status: timeout"); that output counts as a failure too.
fresh_app() {
  local rc out tag="${1:-fresh}"
  FRESH_FAIL=""
  FRESH_DIAG=""
  recover_foreground || return 1
  rc=0
  adb shell am force-stop "$PACKAGE" || rc=$?
  if [ "$rc" -ne 0 ]; then
    FRESH_FAIL="am force-stop failed (exit $rc)"
    log "ERROR: $FRESH_FAIL"
    return "$rc"
  fi
  out="$(adb shell pm clear "$PACKAGE" 2>&1)" || rc=$?
  if [ "$rc" -ne 0 ]; then
    FRESH_FAIL="pm clear failed (exit $rc)"
    log "ERROR: $FRESH_FAIL"
    return "$rc"
  fi
  if echo "$out" | grep -qiE 'fail|error|exception'; then
    FRESH_FAIL="pm clear reported a failure ($(echo "$out" | tr -d '\r' | tr '\n' ' ' | head -c 120))"
    log "ERROR: $FRESH_FAIL"
    return 1
  fi
  # The activity start gets exactly one more attempt, here and not in the adb wrapper (which never retries
  # a state changing call), and only after a timeout: the wrapper returned 124 (also for a call killed
  # with 137), or am start -W printed "Status: timeout". On the CI emulator the start is sometimes
  # accepted and the process started, then killed with "remove task" and "failed to attach", and
  # am start -W waits until the limit. Before the second start the app is force-stopped, so a half
  # started process cannot linger and the second start begins from a stopped app. The data is not
  # cleared again: the lost start ran on the data pm clear just cleared, and a second pm clear would be
  # one more state changing call that can itself time out. Any other failure (an error exit, or output
  # with "Error" or "Exception") fails at once, and a second failure of any kind fails closed with
  # "failed twice" in FRESH_FAIL.
  # Before that force-stop the focused window is read (dumpsys window, read-only), because the force-stop
  # would remove an ANR or crash dialog of the app itself before anything saw it, and the second start
  # could then succeed and hide the fault. That dialog is handled as everywhere else
  # (dismiss_system_dialog): APP_FAULT is set, diagnostics are collected and fresh_app returns 1 without
  # a force-stop or a second start. A dialog of another package (System UI, the launcher) is dismissed
  # and the recovery goes on, unless the focus read after tapping Close app is unavailable: then
  # FOCUS_FAIL and FOCUS_UNREADABLE are set (see dismiss_system_dialog) and fresh_app returns 1 without
  # the force-stop and the second start; the caller collects the diagnostics.
  # The force-stop and the second start run only when the read confirmed that no app fault is showing.
  # When the read is unavailable, the state is unknown, not healthy: the dumpsys call exited non-zero
  # (including a timeout, 124, or 137 reported as 124, still failing after the wrapper's one read-only
  # retry), or its output has no mCurrentFocus line at all (an empty or broken dumpsys). Then fresh_app
  # collects diagnostics itself (and sets FRESH_DIAG, so the caller does not collect them again), sets
  # FRESH_FAIL to an infrastructure verification failure naming the cause and returns 1, without the
  # force-stop (which could erase an app ANR or crash dialog nobody saw) and without a second start.
  # A successful read whose focus line is "mCurrentFocus=null" is an answer, not a failure: no window
  # has focus, so no app dialog is visible, as in recover_foreground, and the recovery runs.
  # The read is read_focus, which recover_foreground uses too.
  local attempt=1 why first timed_out focus
  while :; do
    rc=0
    out="$(adb shell am start -W -n "$ACTIVITY" 2>&1)" || rc=$?
    why="" timed_out=0
    if [ "$rc" -ne 0 ]; then
      why="exit $rc"
      first="am start -W failed ($why)"
      [ "$rc" -eq 124 ] && timed_out=1
    elif echo "$out" | grep -qiE 'error|exception|status: *timeout'; then
      rc=1
      why="$(echo "$out" | tr -d '\r' | grep -iE 'error|exception|status' | tr '\n' ' ' | head -c 120)"
      first="am start -W reported a failure ($why)"
      why="reported: $why"
      if ! echo "$out" | grep -qiE 'error|exception'; then timed_out=1; fi
    fi
    [ -z "$why" ] && return 0
    if [ "$attempt" -ge 2 ]; then
      FRESH_FAIL="am start -W failed twice ($why)"
      log "ERROR: $FRESH_FAIL"
      return "$rc"
    fi
    if [ "$timed_out" -eq 0 ]; then
      FRESH_FAIL="$first"
      log "ERROR: $FRESH_FAIL"
      return "$rc"
    fi
    if ! read_focus; then
      FRESH_FAIL="focused window unreadable after the timed out am start -W ($FOCUS_CAUSE); app fault could not be ruled out"
      log "ERROR: $FRESH_FAIL; not force-stopping and not starting again"
      collect_diag "$tag-focus-unreadable"
      FRESH_DIAG=1
      return 1
    fi
    focus="$FOCUS_LINE"
    case "$focus" in
      *"Not Responding"* | *"Application Error"*)
        if ! dismiss_system_dialog "$focus"; then
          if [ -n "$FOCUS_UNREADABLE" ]; then
            log "ERROR: $FOCUS_FAIL after the timed out am start -W; not force-stopping and not starting again"
            return 1
          fi
          FRESH_FAIL="am start -W timed out ($why) with the app's own ANR or crash dialog in focus"
          log "ERROR: $FRESH_FAIL; not force-stopping and not starting again"
          return 1
        fi ;;
      *"mCurrentFocus=null"*) log "NOTE: no focused window after the timed out am start -W (mCurrentFocus=null); no app dialog visible" ;;
    esac
    log "NOTE: am start -W timed out ($why); force-stopping the app and starting it once more"
    rc=0
    adb shell am force-stop "$PACKAGE" || rc=$?
    if [ "$rc" -ne 0 ]; then
      FRESH_FAIL="am force-stop after a timed out am start -W failed (exit $rc)"
      log "ERROR: $FRESH_FAIL"
      return "$rc"
    fi
    attempt=2
  done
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

# config_failed <name> <orientation> <settings note>: records FAILED for an app fault (APP_FAULT), an
# app that could not be focused or whose focused window could not be read (FOCUS_FAIL) or a failed force-stop, pm clear or start in fresh_app
# (FRESH_FAIL, which names the command), with no screenshots. Diagnostics come from the fault or from
# fresh_app (FRESH_DIAG), or are collected now. Force-stopping the app afterwards is cleanup so the next configuration does not meet the
# same dialog; it does not make this configuration succeed.
config_failed() {
  local name="$1" want="$2" note="$3" why
  why="${APP_FAULT:-${FOCUS_FAIL:-${FRESH_FAIL:-unknown}}}"
  if [ -z "$APP_FAULT" ] && [ -z "$FRESH_DIAG" ]; then
    if [ -n "$FRESH_FAIL" ]; then collect_diag "$name-fresh"; else collect_diag "$name-focus"; fi
  fi
  RESULTS+=("$name: FAILED ($why; $want expected; settings: $note; diag: $DIAG_FILES)")
  log "ERROR: $name failed: $why"
  adb shell am force-stop "$PACKAGE" || true
  rm -f "$OUT/$LABEL-$name-idle.png" "$OUT/$LABEL-$name-running.png"
}

# capture_config <name> <portrait|landscape>: idle and running screenshots in the current device settings.
capture_config() {
  local name="$1" want="$2" dump="$WORK/$1.xml" ok=1 reason="" note
  note="${SETTING_NOTE:-no read-back}"
  SIZES=()
  BAD_REASON=""
  APP_FAULT=""
  FOCUS_FAIL=""
  FOCUS_UNREADABLE=""
  FRESH_FAIL=""
  FRESH_DIAG=""
  if [ -n "$SETTING_BAD" ]; then ok=0; reason="$SETTING_BAD"; fi
  if ! fresh_app "$name"; then
    config_failed "$name" "$want" "$note"
    return 0
  fi
  if ! ensure_orientation "$want"; then
    log "NOTE: $want not reached for $name"
    if [ -n "$APP_FAULT" ] || [ -n "$FOCUS_UNREADABLE" ]; then
      config_failed "$name" "$want" "$note"
      return 0
    fi
    collect_diag "$name-orientation"
    note="$note; diag: $DIAG_FILES"
  fi
  if ! find_start "$want" "$dump"; then
    if [ -n "$APP_FAULT" ] || [ -n "$FOCUS_FAIL" ]; then
      config_failed "$name" "$want" "$note"
      return 0
    fi
    collect_diag "$name-start"
    RESULTS+=("$name: FAILED (start control $TAG_START not found after $SCROLLS scroll gestures; settings: $note; diag: $DIAG_FILES)")
    return 0
  fi
  if [ "$SCROLLS" -gt 0 ]; then note="$note; scrolled $SCROLLS times to reach Start"; fi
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
    RESULTS+=("$name: FAILED ($reason; $want expected; ${SIZES[*]:-no sizes}; settings: $note)")
  elif [ "$ok" -eq 1 ]; then
    RESULTS+=("$name: ok ($want, ${SIZES[*]}; settings: $note)")
  fi
}

# ---- run ----

# record_completed <suffix> <scale> <description>: records a completed one minute session with the given
# animation scale to $LABEL-completed-<suffix>.mp4. Problems here are warnings, never FAILED.
record_completed() {
  local suffix="$1" scale="$2" desc="$3" video="$LABEL-completed-$1.mp4"
  local size pw ph rw rh rec_size="" done_seen=0 i REC_PID
  local dump="$WORK/rec-$suffix.xml" poll="$WORK/rec-poll-$suffix.xml"
  set_anim "$scale"
  size="$(physical_size)"
  if [ -n "$size" ]; then
    read -r pw ph <<< "$size"
    rw=$(( pw / 4 * 2 ))
    rh=$(( ph / 4 * 2 ))
    rec_size="--size ${rw}x${rh}"
  fi
  log "recording $video: animation scale $scale, size ${rec_size:-device default}"
  APP_FAULT=""
  FOCUS_FAIL=""
  FOCUS_UNREADABLE=""
  FRESH_FAIL=""
  FRESH_DIAG=""
  if ! fresh_app "record-$suffix"; then
    [ -n "$FRESH_DIAG" ] || collect_diag "record-$suffix"
    RESULTS+=("completed recording $suffix: WARNING no video, app not usable (${APP_FAULT:-${FOCUS_FAIL:-${FRESH_FAIL:-unknown}}}; diag: $DIAG_FILES)")
    adb shell am force-stop "$PACKAGE" || true
    set_anim 0
    return 0
  fi
  if ! wait_for_node "$dump" "$TAG_START" 30; then
    collect_diag "record-$suffix"
    RESULTS+=("completed recording $suffix: WARNING no video, start control $TAG_START not found (diag: $DIAG_FILES)")
    set_anim 0
    return 0
  fi
  adb shell rm -f "/sdcard/$video"
  # Bounded above the recording's own time limit (not the 60 s per call limit) and not retried.
  # shellcheck disable=SC2086
  ADB_RETRIES=0 adb_bounded "$((RECORD_TIME_LIMIT + 60))" shell screenrecord --time-limit "$RECORD_TIME_LIMIT" $rec_size "/sdcard/$video" &
  REC_PID=$!
  sleep 2
  tap_node "$dump" "$TAG_PRESET_ONE_MINUTE" || log "NOTE: 1 minute preset not found, using the default preset"
  sleep 1
  dump_ui "$dump" || true
  if tap_node "$dump" "$TAG_START"; then
    for ((i = 0; i < POLL_SECONDS; i++)); do
      if dump_ui "$poll" && { has_node "$poll" "$TAG_DONE" || has_text "$poll" "$DONE_TEXT"; }; then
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
    if adb pull "/sdcard/$video" "$OUT/$video" >/dev/null 2>&1 && [ -s "$OUT/$video" ]; then
      if [ "$done_seen" -eq 1 ]; then
        RESULTS+=("completed recording $suffix: ok ($desc; completed state detected)")
      else
        RESULTS+=("completed recording $suffix: WARNING completed state NOT detected, not ok ($desc; fixed wait used)")
      fi
      ANIM_FILES+=("$video: $desc")
    else
      RESULTS+=("completed recording $suffix: WARNING could not pull the video")
    fi
  else
    adb shell pkill -2 screenrecord || true
    wait "$REC_PID" || true
    RESULTS+=("completed recording $suffix: WARNING session did not start")
  fi
  set_anim 0
}

adb shell pm clear "$PACKAGE" >/dev/null 2>&1 || true
adb install -r "$APK" >/dev/null
log "installed $APK as $LABEL"
set_anim 0
set_rotation 0

apply_display 1.0 no || true
capture_config light portrait

apply_display 1.0 yes || true
capture_config dark portrait

apply_display 2.0 no || true
capture_config font2 portrait

set_rotation 1
apply_display 2.0 no || true
capture_config font2-landscape landscape
reset_device
if ! wait_orientation portrait 15; then
  collect_diag "final-portrait"
  RESULTS+=("final portrait wait: WARNING display did not return to portrait (diag: $DIAG_FILES)")
fi

# Recordings of a completed session: animations on, then the reduced motion path.
record_completed animated 1 "animations on (animator_duration_scale 1)"
record_completed reduced-motion 0 "animations off (animator_duration_scale 0, reduced motion path)"

{
  echo "label: $LABEL"
  echo "apk: $(basename "$APK")"
  echo "apk sha256: $(sha256sum "$APK" | cut -d' ' -f1)"
  echo "emulator API level: $(adb shell getprop ro.build.version.sdk | tr -d '\r')"
  echo "date (UTC): $(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "configurations: light, dark, font2 (font scale 2.0, light), font2-landscape (font scale 2.0, landscape)"
  echo "screenshots produced: $SHOTS"
  echo "each configuration is checked: portrait must be taller than wide, landscape wider than tall"
  echo "font scale and night mode are read back (settings get, cmd uimode night) and listed per result"
  echo "recording lines start with 'completed recording'; their problems are WARNING, not FAILED"
  echo "animation mode per file:"
  for a in "${ANIM_FILES[@]}"; do echo "  - $a"; done
  echo "results:"
  for r in "${RESULTS[@]}"; do echo "  - $r"; done
} > "$OUT/manifest.txt"
cat "$OUT/manifest.txt"

if [ "$SHOTS" -eq 0 ]; then
  echo "FAIL: no screenshot was produced for $LABEL" >&2
  exit 1
fi
