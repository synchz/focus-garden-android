#!/usr/bin/env bash
# Self test of capture-screens.sh (the visual evidence capture) without an emulator.
#
# Puts a fake adb and a no-op sleep first on PATH and runs the script once per scenario with short
# adb limits (CAPTURE_ADB_TIMEOUT, CAPTURE_ADB_KILL_AFTER). It checks that a normal run gives ok
# results, and that a pm clear that times out, a failing force-stop or an am start -W that reports an
# error make every configuration FAILED and every recording a WARNING, naming the failed command, and
# never ok. It also checks that pm clear and taps are not retried after a timeout while a read-only call
# is. Needs bash, python3 and coreutils (timeout).
set -euo pipefail

SCRIPT="$(cd "$(dirname "$0")" && pwd)/capture-screens.sh"
REAL_SLEEP="$(command -v sleep)"
WORK="$(mktemp -d)"
trap '[ -n "${KEEP_WORK:-}" ] || rm -rf "$WORK"' EXIT

mkdir -p "$WORK/bin" "$WORK/apk"
touch "$WORK/apk/app.apk"

python3 -I - "$WORK" <<'EOF'
import os, struct, sys, zlib
def png(path, w, h):
    raw = b"".join(b"\x00" + bytes(w * 3) for _ in range(h))
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xffffffff)
    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
                + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))
png(os.path.join(sys.argv[1], "portrait.png"), 40, 80)
png(os.path.join(sys.argv[1], "landscape.png"), 80, 40)
EOF

cat > "$WORK/dump.xml" <<'EOF'
<?xml version="1.0" encoding="UTF-8"?><hierarchy rotation="0">
<node resource-id="focus_preset_MINUTES_1" text="1 min" bounds="[0,0][10,10]"/>
<node resource-id="focus_start" text="Start" bounds="[0,10][10,20]"/>
<node resource-id="focus_session_status" text="Focusing" bounds="[0,20][10,30]"/>
<node resource-id="focus_cancel" text="Cancel" bounds="[0,30][10,40]"/>
<node resource-id="focus_cancel_confirm" text="Cancel session" bounds="[0,40][10,50]"/>
<node resource-id="focus_done" text="Session complete" bounds="[0,50][10,60]"/>
</hierarchy>
EOF

# A no-op sleep keeps the run fast; the fake adb uses the real one to hang.
printf '#!/bin/sh\nexit 0\n' > "$WORK/bin/sleep"
chmod +x "$WORK/bin/sleep"

cat > "$WORK/bin/adb" <<EOF
#!/usr/bin/env bash
REAL_SLEEP="$REAL_SLEEP"
EOF
cat >> "$WORK/bin/adb" <<'EOF'
# Fake adb. FAKE_MODE: ok, pm-clear-hang (every pm clear hangs past the limit), force-stop-fail
# (am force-stop exits 1), am-start-error (am start -W exits 0 but prints an error), getprop-hang
# (the read-only getprop hangs: it must be retried once). Device state lives in $FAKE_WORK/state.
# Every call is appended to $FAKE_WORK/calls.
set -u
st="$FAKE_WORK/state"
mkdir -p "$st"
echo "$*" >> "$FAKE_WORK/calls"
hang() { exec "$REAL_SLEEP" 30; }
case "$1" in
  install|logcat) exit 0 ;;
  exec-out)
    if [ "$(cat "$st/rotation" 2>/dev/null || echo 0)" = 1 ]; then cat "$FAKE_WORK/landscape.png"; else cat "$FAKE_WORK/portrait.png"; fi
    exit 0 ;;
  pull)
    case "$2" in
      */window_dump.xml) cp "$FAKE_WORK/dump.xml" "$3" ;;
      *.mp4) printf 'fake video' > "$3" ;;
      *) exit 1 ;;
    esac
    exit 0 ;;
  shell) shift ;;
  *) echo "fake adb: unexpected $*" >&2; exit 1 ;;
esac
case "$1 ${2:-}" in
  "settings put")
    [ "$3 $4" = "system font_scale" ] && echo "$5" > "$st/font"
    exit 0 ;;
  "settings get")
    [ "$3 $4" = "system font_scale" ] && cat "$st/font" 2>/dev/null
    exit 0 ;;
  "cmd uimode")
    if [ "$#" -ge 4 ]; then echo "$4" > "$st/night"; else echo "Night mode: $(cat "$st/night" 2>/dev/null || echo no)"; fi
    exit 0 ;;
  "cmd window" | "wm user-rotation")
    [ "$1" = cmd ] && shift
    case "$3" in lock) echo "$4" > "$st/rotation" ;; free) echo 0 > "$st/rotation" ;; esac
    exit 0 ;;
  "wm size") echo "Physical size: 1080x1920"; exit 0 ;;
  "dumpsys window")
    echo "  mCurrentFocus=Window{1 u0 org.synchz.focusgarden/org.synchz.focusgarden.MainActivity}"
    echo "  mFocusedApp=ActivityRecord{2 u0 org.synchz.focusgarden/.MainActivity t3}"
    exit 0 ;;
  "dumpsys activity") exit 0 ;;
  "am force-stop")
    [ "$FAKE_MODE" = force-stop-fail ] && { echo "Exception occurred while executing 'force-stop'" >&2; exit 1; }
    exit 0 ;;
  "pm clear")
    [ "$FAKE_MODE" = pm-clear-hang ] && hang
    echo Success; exit 0 ;;
  "am start")
    if [ "$3" = -W ]; then
      if [ "$FAKE_MODE" = am-start-error ]; then
        echo "Starting: Intent { cmp=org.synchz.focusgarden/.MainActivity }"
        echo "Error type 3"
        echo "Error: Activity class {org.synchz.focusgarden/org.synchz.focusgarden.MainActivity} does not exist."
        exit 0
      fi
      echo "Starting: Intent { cmp=org.synchz.focusgarden/.MainActivity }"
      echo "Status: ok"
    fi
    exit 0 ;;
  "input tap" | "input swipe" | "input keyevent") exit 0 ;;
  "uiautomator dump") echo "UI hierchary dumped to: /sdcard/window_dump.xml"; exit 0 ;;
  "rm -f" | "pkill -2" | "screenrecord --time-limit") exit 0 ;;
  "getprop ro.build.version.sdk")
    [ "$FAKE_MODE" = getprop-hang ] && hang
    echo 34; exit 0 ;;
esac
echo "fake adb: unexpected shell $*" >&2; exit 1
EOF
chmod +x "$WORK/bin/adb"

failures=0
fail() { echo "FAIL: $1: $2"; failures=$((failures + 1)); }

# run_mode <mode>: runs the script; sets STATUS, MANIFEST, LOGFILE.
run_mode() {
  local mode="$1"
  OUTDIR="$WORK/out-$mode"
  LOGFILE="$WORK/log-$mode"
  rm -rf "$WORK/state" "$WORK/calls"
  set +e
  env PATH="$WORK/bin:$PATH" FAKE_WORK="$WORK" FAKE_MODE="$mode" CAPTURE_ADB_TIMEOUT=1 CAPTURE_ADB_KILL_AFTER=1 \
    bash "$SCRIPT" "$WORK/apk/app.apk" fake "$OUTDIR" > "$LOGFILE" 2>&1
  STATUS=$?
  set -e
  MANIFEST="$OUTDIR/manifest.txt"
  if [ ! -f "$MANIFEST" ]; then fail "$mode" "no manifest (exit $STATUS)"; tail -n 20 "$LOGFILE"; return 1; fi
}

CONFIGS="light dark font2 font2-landscape"

# A normal run: four ok configurations and two ok recordings, nothing FAILED or WARNING.
check_ok() {
  local mode="$1" bad=0 c
  run_mode "$mode" || return 0
  [ "$STATUS" -eq 0 ] || { fail "$mode" "exit $STATUS, expected 0"; bad=1; }
  for c in $CONFIGS; do
    grep -qE -- "^  - $c: ok \(" "$MANIFEST" || { fail "$mode" "$c is not ok"; bad=1; }
  done
  for c in animated reduced-motion; do
    grep -qF -- "completed recording $c: ok" "$MANIFEST" || { fail "$mode" "recording $c is not ok"; bad=1; }
  done
  if sed -n '/^results:/,$p' "$MANIFEST" | grep -qE 'FAILED|WARNING'; then fail "$mode" "manifest has FAILED or WARNING"; bad=1; fi
  [ "$bad" -eq 0 ] || cat "$MANIFEST"
  [ "$bad" -eq 0 ] && echo "ok: $mode: 4 configurations and 2 recordings ok"
  return 0
}

# A run where fresh_app fails: every configuration FAILED and every recording a WARNING with <reason>,
# no ok result, no screenshot (exit 1).
check_fresh_fail() {
  local mode="$1" reason="$2" bad=0 c
  run_mode "$mode" || return 0
  [ "$STATUS" -eq 1 ] || { fail "$mode" "exit $STATUS, expected 1 (no screenshots)"; bad=1; }
  for c in $CONFIGS; do
    grep -qF -- "  - $c: FAILED ($reason" "$MANIFEST" || { fail "$mode" "$c is not FAILED with '$reason'"; bad=1; }
  done
  for c in animated reduced-motion; do
    grep -qF -- "completed recording $c: WARNING no video, app not usable ($reason" "$MANIFEST" \
      || { fail "$mode" "recording $c is not a WARNING with '$reason'"; bad=1; }
  done
  if grep -qE ': ok' "$MANIFEST"; then fail "$mode" "manifest has an ok result"; bad=1; fi
  if ls "$OUTDIR"/fake-*-idle.png "$OUTDIR"/fake-*-running.png >/dev/null 2>&1; then
    fail "$mode" "screenshots were kept"; bad=1
  fi
  [ "$bad" -eq 0 ] || cat "$MANIFEST"
  [ "$bad" -eq 0 ] && echo "ok: $mode: every configuration FAILED and every recording WARNING with '$reason'"
  return 0
}

check_ok ok

check_fresh_fail pm-clear-hang "pm clear failed (exit 124)"
# N04: pm clear is not retried after a timeout (one NOTE per call, never an attempt 2).
if grep -qE 'NOTE: adb shell pm clear .* \(attempt 2\)' "$LOGFILE"; then
  fail pm-clear-hang "pm clear was retried after a timeout"
elif ! grep -qE 'NOTE: adb shell pm clear .* \(attempt 1\)' "$LOGFILE"; then
  fail pm-clear-hang "no timeout NOTE for pm clear"
else
  echo "ok: pm-clear-hang: pm clear timed out and was not retried"
fi

check_fresh_fail force-stop-fail "am force-stop failed (exit 1)"
# Only the script's initial pm clear (before install) may run; fresh_app stops at the failed force-stop.
if [ "$(grep -c '^shell pm clear' "$WORK/calls")" -ne 1 ]; then
  fail force-stop-fail "pm clear ran after a failed force-stop"
else
  echo "ok: force-stop-fail: pm clear did not run after the failed force-stop"
fi

check_fresh_fail am-start-error "am start -W reported a failure"

# N04, the other side: a read-only call that times out is retried once, and the run is still ok.
check_ok getprop-hang
if grep -qE 'NOTE: adb shell getprop .* \(attempt 2\)' "$LOGFILE"; then
  echo "ok: getprop-hang: the read-only getprop was retried once"
else
  fail getprop-hang "getprop was not retried"
fi

# N04: the no-retry rule in the wrapper covers taps, swipes, key events, force-stop and pm clear.
if bash -c '
  set -e
  eval "$(sed -n "/^adb_no_retry() {/,/^}/p" "$1")"
  for c in "shell input tap 1 2" "shell input swipe 1 2 3 4 400" "shell input keyevent KEYCODE_BACK" \
           "shell am force-stop p" "shell pm clear p"; do
    adb_no_retry $c || { echo "retried: $c"; exit 1; }
  done
  for c in "shell dumpsys window" "shell settings get system font_scale" "exec-out screencap -p" \
           "shell am start -n a" "pull /sdcard/x y"; do
    if adb_no_retry $c; then echo "not retried: $c"; exit 1; fi
  done
' _ "$SCRIPT"; then
  echo "ok: adb_no_retry covers taps, swipes, key events, force-stop and pm clear only"
else
  fail adb_no_retry "wrong classification"
fi

if [ "$failures" -ne 0 ]; then
  echo "test-capture-screens: $failures failure(s)"
  exit 1
fi
echo "test-capture-screens: all scenarios passed"
