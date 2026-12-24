#!/usr/bin/env bash
# Self test of capture-screens.sh (the visual evidence capture) without an emulator.
#
# Puts a fake adb and a no-op sleep first on PATH and runs the script once per scenario with short
# adb limits (CAPTURE_ADB_TIMEOUT, CAPTURE_ADB_KILL_AFTER). It checks that a normal run gives ok
# results, and that a pm clear that times out, an am start -W that times out twice, a failing force-stop
# or an am start -W that reports an error make every configuration FAILED and every recording a WARNING,
# naming the failed command, and never ok. An am start -W that times out once is started once more by
# fresh_app (not by the wrapper) and the run is ok. An am start -W that times out while the app's own ANR
# dialog is in focus is an app fault: FAILED with no recovery force-stop and no second start (B03),
# while another package's ANR dialog after the timeout is dismissed and the recovery still runs. A
# recovery force-stop that fails stops fresh_app before a second start (N05). A focused window that
# cannot be read after the timed out start (dumpsys window fails, hangs past its retry, or prints no
# mCurrentFocus line) is an infrastructure verification failure: FAILED with no recovery force-stop
# and no second start, diagnostics kept (B03); a dumpsys that hangs once and succeeds on its read-only
# retry still lets the recovery run, and a read that prints "mCurrentFocus=null" (no window has focus)
# is an answer: the recovery runs and the run is ok (N07). The same fail closed rule holds for the
# focus reads of recover_foreground: a read that fails, hangs past its retry or prints no mCurrentFocus
# line makes every configuration FAILED and every recording a WARNING with the reason, with no BACK and
# no activity start after the unreadable read, while "mCurrentFocus=null" there still gets BACK and a
# restart. The read after tapping "Close app" on another package's ANR dialog follows the same rule
# (B01, PR #24 review): when it fails, hangs past its retry, prints nothing or prints no mCurrentFocus
# line, every affected configuration is FAILED and every recording a WARNING with the reason, with no
# activity start and no force-stop of that package after it, diagnostics once each, and no further
# landscape attempt; a confirmed dismissal (or "mCurrentFocus=null") lets the recovery go on, and a
# dialog confirmed still present is force-stopped as before. A dumpsys window that ignores SIGTERM after
# the timed out start (exit 137) counts as unavailable too. It also checks that only read-only calls (the adb_read_only allowlist) are
# retried after a timeout, and that a call which ignores SIGTERM is killed by "timeout -k" (exit 137),
# which counts as a timeout too. Needs bash, python3 and coreutils (timeout).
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

# An ANR dialog of System UI with its "Close app" button (aerr_close), for the dialog-* modes.
cat > "$WORK/dialog.xml" <<'EOF'
<?xml version="1.0" encoding="UTF-8"?><hierarchy rotation="0">
<node resource-id="android:id/alertTitle" text="System UI isn't responding" bounds="[100,100][300,140]"/>
<node resource-id="android:id/aerr_close" text="Close app" bounds="[100,200][300,260]"/>
<node resource-id="android:id/aerr_wait" text="Wait" bounds="[100,260][300,320]"/>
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
# Fake adb. FAKE_MODE: ok, pm-clear-hang (every pm clear hangs past the limit), am-start-hang (every
# am start -W hangs), am-start-hang-once (only the first am start -W of the run hangs), am-start-status-timeout
# (every am start -W exits 0 but prints "Status: timeout"), force-stop-fail (am force-stop exits 1),
# am-start-error (am start -W exits 0 but prints an error), getprop-hang (the read-only getprop hangs: it
# must be retried once), am-start-hang-app-anr (every am start -W hangs and leaves the app's own ANR dialog
# in focus until the app is force-stopped), am-start-hang-once-sysui-anr (the first am start -W hangs and
# leaves a System UI ANR dialog in focus until System UI is force-stopped), recovery-force-stop-fail
# (every am start -W hangs, and the force-stop right after a timed out start exits 1),
# am-start-hang-dumpsys-fail, am-start-hang-dumpsys-hang and am-start-hang-dumpsys-empty (every
# am start -W hangs, and dumpsys window then exits 1, hangs on every attempt, or exits 0 with no
# mCurrentFocus line, until the app is force-stopped), am-start-hang-once-dumpsys-hang-once (the first
# am start -W hangs and the next dumpsys window hangs once, so its read-only retry succeeds),
# am-start-hang-once-focus-null (the first am start -W hangs and the next dumpsys window prints
# "mCurrentFocus=null"). Modes for the reads of recover_foreground: recover-dumpsys-fail,
# recover-dumpsys-hang and recover-dumpsys-empty (every dumpsys window exits 1, hangs on every attempt, or
# exits 0 with no mCurrentFocus line), recover-dumpsys-hang-once (the first dumpsys window of the run
# hangs once, so its retry succeeds), recover-launcher-1-dumpsys-fail and recover-launcher-3-dumpsys-fail
# (the first 1 or 3 dumpsys window calls show the launcher in focus, every later one exits 1, so the read
# fails in round 2 or after the last round), recover-focus-null-once (the first dumpsys window of the run
# prints "mCurrentFocus=null"). Modes dialog-<when>-<after> (B01): a System UI ANR dialog with a
# "Close app" button (aerr_close in the UI dump) comes into focus; <when> is config (on every font scale
# or animation scale change, so in every configuration and recording), landscape (once, at the first
# rotation reset of a landscape attempt, so in wait_orientation) or start (with the first am start -W,
# which hangs). The tap on aerr_close closes the dialog, except for <after> stays, and the next dumpsys
# window then exits 1 (dumpsys-fail), hangs on both attempts (dumpsys-hang), prints nothing
# (dumpsys-blank), prints no mCurrentFocus line (dumpsys-empty), prints "mCurrentFocus=null"
# (focus-null), or reads normally (dismissed, stays). A force-stop of System UI closes the dialog.
# A mode ending
# in -ignore-term hangs with SIGTERM ignored (the ignored disposition survives exec), so only the
# SIGKILL of "timeout -k" ends it and the wrapper sees exit 137. Device state lives in
# $FAKE_WORK/state. Every call is appended to $FAKE_WORK/calls.
set -u
st="$FAKE_WORK/state"
mkdir -p "$st"
echo "$*" >> "$FAKE_WORK/calls"
IGNORE_TERM=0
case "$FAKE_MODE" in *-ignore-term) IGNORE_TERM=1; FAKE_MODE="${FAKE_MODE%-ignore-term}" ;; esac
DWHEN="" DAFTER=""
case "$FAKE_MODE" in
  dialog-*) DWHEN="${FAKE_MODE#dialog-}"; DAFTER="${DWHEN#*-}"; DWHEN="${DWHEN%%-*}" ;;
esac
hang() {
  if [ "$IGNORE_TERM" = 1 ]; then trap '' TERM; fi
  exec "$REAL_SLEEP" 30
}
case "$1" in
  install|logcat) exit 0 ;;
  exec-out)
    if [ "$(cat "$st/rotation" 2>/dev/null || echo 0)" = 1 ]; then cat "$FAKE_WORK/landscape.png"; else cat "$FAKE_WORK/portrait.png"; fi
    exit 0 ;;
  pull)
    case "$2" in
      */window_dump.xml)
        if [ -e "$st/dialog" ]; then cp "$FAKE_WORK/dialog.xml" "$3"; else cp "$FAKE_WORK/dump.xml" "$3"; fi ;;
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
    if [ "$DWHEN" = config ]; then
      case "$3 $4" in "system font_scale" | "global animator_duration_scale") touch "$st/dialog" ;; esac
    fi
    exit 0 ;;
  "settings get")
    [ "$3 $4" = "system font_scale" ] && cat "$st/font" 2>/dev/null
    exit 0 ;;
  "cmd uimode")
    if [ "$#" -ge 4 ]; then echo "$4" > "$st/night"; else echo "Night mode: $(cat "$st/night" 2>/dev/null || echo no)"; fi
    exit 0 ;;
  "cmd window" | "wm user-rotation")
    [ "$1" = cmd ] && shift
    if [ "$DWHEN" = landscape ] && [ "$3" = free ] && [ "$(cat "$st/rotation" 2>/dev/null || echo 0)" = 1 ] \
      && [ ! -e "$st/landscape-armed" ]; then
      touch "$st/landscape-armed" "$st/dialog"
    fi
    case "$3" in lock) echo "$4" > "$st/rotation" ;; free) echo 0 > "$st/rotation" ;; esac
    exit 0 ;;
  "wm size") echo "Physical size: 1080x1920"; exit 0 ;;
  "dumpsys window")
    if [ -e "$st/after-tap" ]; then
      case "$DAFTER" in
        dumpsys-fail) rm -f "$st/after-tap"; echo "Error: dumpsys window failed" >&2; exit 1 ;;
        dumpsys-hang)
          h=$(( $(cat "$st/after-tap-hangs" 2>/dev/null || echo 0) + 1 ))
          echo "$h" > "$st/after-tap-hangs"
          [ "$h" -ge 2 ] && rm -f "$st/after-tap" "$st/after-tap-hangs"
          hang ;;
        dumpsys-blank) rm -f "$st/after-tap"; exit 0 ;;
        dumpsys-empty) rm -f "$st/after-tap"; echo "  mFocusedApp=null"; exit 0 ;;
        focus-null) rm -f "$st/after-tap"; echo "  mCurrentFocus=null"; echo "  mFocusedApp=null"; exit 0 ;;
        *) rm -f "$st/after-tap" ;;
      esac
    fi
    if [ -e "$st/dialog" ]; then
      echo "  mCurrentFocus=Window{9 u0 Application Not Responding: com.android.systemui}"
      echo "  mFocusedApp=ActivityRecord{2 u0 org.synchz.focusgarden/.MainActivity t3}"
      exit 0
    fi
    case "$FAKE_MODE" in
      recover-dumpsys-fail) echo "Error: dumpsys window failed" >&2; exit 1 ;;
      recover-dumpsys-hang) hang ;;
      recover-dumpsys-empty) echo "  mFocusedApp=null"; exit 0 ;;
      recover-dumpsys-hang-once)
        if [ ! -e "$st/recover-hung" ]; then touch "$st/recover-hung"; hang; fi ;;
      recover-launcher-1-dumpsys-fail | recover-launcher-3-dumpsys-fail)
        n="${FAKE_MODE#recover-launcher-}"
        n="${n%-dumpsys-fail}"
        c=$(( $(cat "$st/dumpsys-count" 2>/dev/null || echo 0) + 1 ))
        echo "$c" > "$st/dumpsys-count"
        if [ "$c" -le "$n" ]; then
          echo "  mCurrentFocus=Window{5 u0 com.google.android.apps.nexuslauncher/com.google.android.apps.nexuslauncher.NexusLauncherActivity}"
          exit 0
        fi
        echo "Error: dumpsys window failed" >&2; exit 1 ;;
      recover-focus-null-once)
        if [ ! -e "$st/null-shown" ]; then touch "$st/null-shown"; echo "  mCurrentFocus=null"; echo "  mFocusedApp=null"; exit 0; fi ;;
    esac
    if [ -e "$st/focus-null-once" ]; then
      rm -f "$st/focus-null-once"
      echo "  mCurrentFocus=null"
      echo "  mFocusedApp=null"
      exit 0
    fi
    if [ -e "$st/dumpsys-broken" ]; then
      case "$FAKE_MODE" in
        am-start-hang-dumpsys-fail) echo "Error: dumpsys window failed" >&2; exit 1 ;;
        am-start-hang-dumpsys-hang) hang ;;
        am-start-hang-dumpsys-empty) echo "  mFocusedApp=null"; exit 0 ;;
      esac
    fi
    if [ -e "$st/dumpsys-hang-once" ]; then rm -f "$st/dumpsys-hang-once"; hang; fi
    if [ -e "$st/anr-app" ]; then
      echo "  mCurrentFocus=Window{9 u0 Application Not Responding: org.synchz.focusgarden}"
    elif [ -e "$st/anr-sysui" ]; then
      echo "  mCurrentFocus=Window{9 u0 Application Not Responding: com.android.systemui}"
    else
      echo "  mCurrentFocus=Window{1 u0 org.synchz.focusgarden/org.synchz.focusgarden.MainActivity}"
    fi
    echo "  mFocusedApp=ActivityRecord{2 u0 org.synchz.focusgarden/.MainActivity t3}"
    exit 0 ;;
  "dumpsys activity") exit 0 ;;
  "am force-stop")
    [ "$FAKE_MODE" = force-stop-fail ] && { echo "Exception occurred while executing 'force-stop'" >&2; exit 1; }
    if [ "$FAKE_MODE" = recovery-force-stop-fail ] && [ -e "$st/start-timed-out" ]; then
      rm -f "$st/start-timed-out"
      echo "Exception occurred while executing 'force-stop'" >&2; exit 1
    fi
    # Force-stopping a package removes its ANR dialog.
    [ "$3" = org.synchz.focusgarden ] && rm -f "$st/anr-app" "$st/dumpsys-broken"
    [ "$3" = com.android.systemui ] && rm -f "$st/anr-sysui" "$st/dialog"
    exit 0 ;;
  "pm clear")
    [ "$FAKE_MODE" = pm-clear-hang ] && hang
    echo Success; exit 0 ;;
  "am start")
    if [ "$3" = -W ]; then
      if [ "$DWHEN" = start ] && [ ! -e "$st/am-start-hung" ]; then touch "$st/am-start-hung" "$st/dialog"; hang; fi
      [ "$FAKE_MODE" = am-start-hang ] && hang
      [ "$FAKE_MODE" = am-start-hang-app-anr ] && { touch "$st/anr-app"; hang; }
      [ "$FAKE_MODE" = recovery-force-stop-fail ] && { touch "$st/start-timed-out"; hang; }
      case "$FAKE_MODE" in am-start-hang-dumpsys-*) touch "$st/dumpsys-broken"; hang ;; esac
      if [ "$FAKE_MODE" = am-start-hang-once-dumpsys-hang-once ] && [ ! -e "$st/am-start-hung" ]; then
        touch "$st/am-start-hung" "$st/dumpsys-hang-once"; hang
      fi
      if [ "$FAKE_MODE" = am-start-hang-once-focus-null ] && [ ! -e "$st/am-start-hung" ]; then
        touch "$st/am-start-hung" "$st/focus-null-once"; hang
      fi
      if [ "$FAKE_MODE" = am-start-hang-once-sysui-anr ] && [ ! -e "$st/am-start-hung" ]; then
        touch "$st/am-start-hung" "$st/anr-sysui"; hang
      fi
      if [ "$FAKE_MODE" = am-start-hang-once ] && [ ! -e "$st/am-start-hung" ]; then
        touch "$st/am-start-hung"; hang
      fi
      if [ "$FAKE_MODE" = am-start-status-timeout ]; then
        echo "Starting: Intent { cmp=org.synchz.focusgarden/.MainActivity }"
        echo "Status: timeout"
        exit 0
      fi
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
  "input tap")
    if [ -e "$st/dialog" ]; then
      touch "$st/after-tap"
      [ "$DAFTER" = stays ] || rm -f "$st/dialog"
    fi
    exit 0 ;;
  "input swipe" | "input keyevent") exit 0 ;;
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
if grep -qE 'NOTE: adb shell pm clear .* \(attempt 2' "$LOGFILE"; then
  fail pm-clear-hang "pm clear was retried after a timeout"
elif ! grep -qE 'NOTE: adb shell pm clear .* \(attempt 1, exit 124\)' "$LOGFILE"; then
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
if grep -qE 'NOTE: adb shell getprop .* \(attempt 2, exit 124\)' "$LOGFILE"; then
  echo "ok: getprop-hang: the read-only getprop was retried once"
else
  fail getprop-hang "getprop was not retried"
fi

# am_start_retry_checks <mode> <exit>: a timed out am start -W is started exactly once more by fresh_app,
# after a force-stop, never by the wrapper (each call logs only an attempt 1 NOTE).
am_start_retry_checks() {
  local mode="$1" code="$2" starts clears
  if grep -qE 'NOTE: adb shell am start -W .* \(attempt 2' "$LOGFILE"; then
    fail "$mode" "the wrapper retried am start -W after a timeout"; return
  fi
  if ! grep -qE "NOTE: adb shell am start -W .* \(attempt 1, exit $code\)" "$LOGFILE"; then
    fail "$mode" "no exit $code timeout NOTE for am start -W"; return
  fi
  if ! grep -qF "NOTE: am start -W timed out" "$LOGFILE"; then
    fail "$mode" "fresh_app logged no NOTE before the second start"; return
  fi
  # One pm clear before install, then one per fresh_app; each fresh_app starts the activity twice.
  starts="$(grep -c '^shell am start -W' "$WORK/calls")"
  clears="$(grep -c '^shell pm clear' "$WORK/calls")"
  if [ "$starts" -ne $(( 2 * (clears - 1) )) ]; then
    fail "$mode" "$starts am start -W calls for $((clears - 1)) fresh_app runs, expected exactly two each"; return
  fi
  # The second start follows a force-stop.
  if ! awk '/^shell am start -W/ { if (prev_start) bad = 1; prev_start = 1; next }
            /^shell am force-stop/ { prev_start = 0 } END { exit bad }' "$WORK/calls"; then
    fail "$mode" "the second am start -W did not follow a force-stop"; return
  fi
  if ! grep -qF "== failure reason: am start -W failed twice" "$OUTDIR/fake-diag-light-fresh.txt"; then
    fail "$mode" "diagnostics do not name the twice failed am start -W"; return
  fi
  echo "ok: $mode: am start -W timed out twice (exit $code), started once more by fresh_app only, named in the diagnostics"
}

# A lost launch: the first am start -W times out, fresh_app starts it once more and the run is ok.
check_ok am-start-hang-once
if [ "$(grep -c '^shell am start -W' "$WORK/calls")" -ne $(( $(grep -c '^shell pm clear' "$WORK/calls") )) ] \
  || ! grep -qF "NOTE: am start -W timed out (exit 124)" "$LOGFILE" \
  || grep -qE 'NOTE: adb shell am start -W .* \(attempt 2' "$LOGFILE"; then
  fail am-start-hang-once "expected one timed out start, one extra start by fresh_app and no wrapper retry"
else
  echo "ok: am-start-hang-once: the timed out start was started once more by fresh_app and the run is ok"
fi

# B02: an am start -W that times out twice fails fresh_app closed, naming the command and "twice".
check_fresh_fail am-start-hang "am start -W failed twice (exit 124)"
am_start_retry_checks am-start-hang 124

# "Status: timeout" in the output counts as a timeout: one more start, then fail closed.
check_fresh_fail am-start-status-timeout "am start -W failed twice (reported: Status: timeout"
if ! grep -qF "NOTE: am start -W timed out (reported: Status: timeout" "$LOGFILE"; then
  fail am-start-status-timeout "no NOTE for the reported timeout"
else
  echo "ok: am-start-status-timeout: a reported timeout was started once more, then failed closed"
fi

# B03: the first am start -W times out and the app's own ANR dialog is in focus. fresh_app reads the
# focus first and fails with an app fault: no recovery force-stop, no second start, diagnostics kept.
check_fresh_fail am-start-hang-app-anr "app ANR or crash dialog"
b03_bad=""
starts="$(grep -c '^shell am start -W' "$WORK/calls")"
clears="$(grep -c '^shell pm clear' "$WORK/calls")"
if [ "$starts" -ne $((clears - 1)) ]; then
  b03_bad="$starts am start -W calls for $((clears - 1)) fresh_app runs, expected one each (no second start)"
elif grep -qF "force-stopping the app and starting it once more" "$LOGFILE"; then
  b03_bad="fresh_app logged the recovery after an app ANR"
elif ! awk '/^shell am start -W/ { after = 1; read = 0; next }
            after && /^shell dumpsys window/ { read = 1; next }
            after && /^shell am force-stop org.synchz.focusgarden/ { if (!read) bad = 1; after = 0 }
            END { exit bad }' "$WORK/calls"; then
  b03_bad="the app was force-stopped before the focused window was read"
elif ! grep -qF "ERROR: am start -W timed out (exit 124) with the app's own ANR or crash dialog in focus" "$LOGFILE"; then
  b03_bad="no ERROR naming the app ANR after the timed out start"
elif [ ! -f "$OUTDIR/fake-diag-app-fault.txt" ] \
  || ! grep -qF "== failure reason: app ANR or crash dialog" "$OUTDIR/fake-diag-app-fault.txt" \
  || ! grep -qF "Application Not Responding: org.synchz.focusgarden" "$OUTDIR/fake-diag-app-fault.txt"; then
  b03_bad="diagnostics fake-diag-app-fault.txt missing or not naming the app ANR"
elif ! grep -qF "diag: fake-diag-app-fault.txt" "$MANIFEST"; then
  b03_bad="the manifest does not name the app fault diagnostics"
fi
# The only app force-stop right after each timed out start is the cleanup in config_failed or
# record_completed, which comes after the diagnostics (logcat) were collected.
if [ -z "$b03_bad" ] && ! awk '/^shell am start -W/ { after = 1; diag = 0; next }
            after && /^logcat -d/ { diag = 1; next }
            after && /^shell am force-stop org.synchz.focusgarden/ { if (!diag) bad = 1; after = 0 }
            END { exit bad }' "$WORK/calls"; then
  b03_bad="the app was force-stopped before diagnostics were collected"
fi
if [ -n "$b03_bad" ]; then
  fail am-start-hang-app-anr "$b03_bad"
else
  echo "ok: am-start-hang-app-anr: app ANR after a timed out start failed the configuration with no recovery force-stop or second start, diagnostics kept"
fi

# B03, the other side: another package's ANR dialog after the timeout is dismissed (System UI is
# force-stopped), the app is force-stopped and started once more, and the run is ok.
check_ok am-start-hang-once-sysui-anr
if [ "$(grep -c '^shell am start -W' "$WORK/calls")" -ne "$(grep -c '^shell pm clear' "$WORK/calls")" ]; then
  fail am-start-hang-once-sysui-anr "expected exactly one extra am start -W"
elif ! grep -qF "NOTE: force-stopping com.android.systemui to clear its dialog" "$LOGFILE"; then
  fail am-start-hang-once-sysui-anr "the System UI dialog was not dismissed"
elif ! grep -qF "NOTE: am start -W timed out (exit 124); force-stopping the app and starting it once more" "$LOGFILE"; then
  fail am-start-hang-once-sysui-anr "the recovery did not run"
elif grep -qF "fake-diag-app-fault" "$LOGFILE"; then
  fail am-start-hang-once-sysui-anr "another package's dialog was treated as an app fault"
else
  echo "ok: am-start-hang-once-sysui-anr: another package's ANR dialog was dismissed and the recovery ran"
fi

# N05: the recovery force-stop after a timed out start fails. fresh_app fails naming it, and no second
# am start -W runs after it.
check_fresh_fail recovery-force-stop-fail "am force-stop after a timed out am start -W failed (exit 1)"
if [ "$(grep -c '^shell am start -W' "$WORK/calls")" -ne $(( $(grep -c '^shell pm clear' "$WORK/calls") - 1 )) ]; then
  fail recovery-force-stop-fail "a second am start -W ran after the failed recovery force-stop"
elif ! awk '/^shell am start -W/ { if (prev) bad = 1; prev = 1; next } /^shell pm clear/ { prev = 0 } END { exit bad }' "$WORK/calls"; then
  fail recovery-force-stop-fail "two am start -W calls without a pm clear between them"
else
  echo "ok: recovery-force-stop-fail: the failed recovery force-stop is named and no second start ran"
fi

# B03, unreadable focus: the first am start -W times out and the focused window cannot be read
# (dumpsys window exits 1, hangs on both attempts, or prints no mCurrentFocus line). That is an
# infrastructure verification failure: every configuration FAILED and every recording a WARNING with
# the reason, no recovery force-stop of the app and no second am start -W, diagnostics kept and naming
# the reason.
unreadable_checks() {
  local mode="$1" cause="$2" reason bad="" starts clears f
  reason="focused window unreadable after the timed out am start -W ($cause); app fault could not be ruled out"
  check_fresh_fail "$mode" "$reason"
  starts="$(grep -c '^shell am start -W' "$WORK/calls")"
  clears="$(grep -c '^shell pm clear' "$WORK/calls")"
  if [ "$starts" -ne $((clears - 1)) ]; then
    bad="$starts am start -W calls for $((clears - 1)) fresh_app runs, expected one each (no second start)"
  elif grep -qF "force-stopping the app and starting it once more" "$LOGFILE"; then
    bad="fresh_app logged the recovery after an unreadable focus"
  elif ! grep -qF "ERROR: $reason; not force-stopping and not starting again" "$LOGFILE"; then
    bad="no ERROR naming the unreadable focus"
  elif ! awk '/^shell am start -W/ { after = 1; diag = 0; next }
              after && /^logcat -d/ { diag = 1; next }
              after && /^shell am force-stop org.synchz.focusgarden/ { if (!diag) bad = 1; after = 0 }
              END { exit bad }' "$WORK/calls"; then
    bad="the app was force-stopped after the timed out start before diagnostics were collected"
  fi
  for f in light-focus-unreadable dark-focus-unreadable font2-focus-unreadable \
           font2-landscape-focus-unreadable record-animated-focus-unreadable record-reduced-motion-focus-unreadable; do
    [ -n "$bad" ] && break
    if [ ! -f "$OUTDIR/fake-diag-$f.txt" ] || ! grep -qF "== failure reason: $reason" "$OUTDIR/fake-diag-$f.txt"; then
      bad="diagnostics fake-diag-$f.txt missing or not naming the reason"
    elif ! grep -qF "diag: fake-diag-$f.txt" "$MANIFEST"; then
      bad="the manifest does not name fake-diag-$f.txt"
    fi
  done
  if [ -n "$bad" ]; then
    fail "$mode" "$bad"
  else
    echo "ok: $mode: unreadable focus after a timed out start failed closed with no recovery force-stop or second start, diagnostics kept"
  fi
}
unreadable_checks am-start-hang-dumpsys-fail "dumpsys window exit 1"
unreadable_checks am-start-hang-dumpsys-hang "dumpsys window exit 124"
if [ "$(grep -cE 'NOTE: adb shell dumpsys window timed out .* \(attempt 2, exit 124\)' "$LOGFILE")" -lt 1 ]; then
  fail am-start-hang-dumpsys-hang "dumpsys window was not retried once before the read counted as unavailable"
else
  echo "ok: am-start-hang-dumpsys-hang: dumpsys window was retried once before the read counted as unavailable"
fi
unreadable_checks am-start-hang-dumpsys-empty "dumpsys window exit 0 with no mCurrentFocus line"

# The other side: dumpsys window times out once after the timed out start, its read-only retry reads
# a normal focus, so the recovery runs and the run is ok.
check_ok am-start-hang-once-dumpsys-hang-once
if ! grep -qE 'NOTE: adb shell dumpsys window timed out .* \(attempt 1, exit 124\)' "$LOGFILE" \
  || grep -qE 'NOTE: adb shell dumpsys window timed out .* \(attempt 2' "$LOGFILE"; then
  fail am-start-hang-once-dumpsys-hang-once "expected one dumpsys window timeout and a successful retry"
elif ! grep -qF "NOTE: am start -W timed out (exit 124); force-stopping the app and starting it once more" "$LOGFILE"; then
  fail am-start-hang-once-dumpsys-hang-once "the recovery did not run after the retried read"
else
  echo "ok: am-start-hang-once-dumpsys-hang-once: the retried focus read succeeded and the recovery ran"
fi

# N07: the first am start -W times out and dumpsys window then succeeds with "mCurrentFocus=null". That
# is an answer (no window has focus, so no app dialog is visible), not an unreadable read: the recovery
# force-stop and the one more start run, and the run is ok.
check_ok am-start-hang-once-focus-null
if [ "$(grep -c '^shell am start -W' "$WORK/calls")" -ne "$(grep -c '^shell pm clear' "$WORK/calls")" ]; then
  fail am-start-hang-once-focus-null "expected exactly one extra am start -W"
elif ! grep -qF "NOTE: no focused window after the timed out am start -W (mCurrentFocus=null); no app dialog visible" "$LOGFILE"; then
  fail am-start-hang-once-focus-null "no NOTE for mCurrentFocus=null"
elif ! grep -qF "NOTE: am start -W timed out (exit 124); force-stopping the app and starting it once more" "$LOGFILE"; then
  fail am-start-hang-once-focus-null "the recovery did not run"
elif grep -qF "focused window unreadable" "$LOGFILE"; then
  fail am-start-hang-once-focus-null "mCurrentFocus=null was treated as an unreadable focus"
else
  echo "ok: am-start-hang-once-focus-null: mCurrentFocus=null after a timed out start let the recovery run and the run is ok"
fi

# PR #18 review, unreadable focus after SIGTERM: after the timed out start, dumpsys window ignores SIGTERM, so only the SIGKILL of
# "timeout -k" ends it (exit 137, reported as 124). After its read-only retry the read is unavailable:
# FAILED with the unreadable focus reason, no recovery force-stop and no second start.
unreadable_checks am-start-hang-dumpsys-hang-ignore-term "dumpsys window exit 124"
if ! grep -qE 'NOTE: adb shell dumpsys window timed out .* \(attempt 1, exit 137\)' "$LOGFILE" \
  || ! grep -qE 'NOTE: adb shell dumpsys window timed out .* \(attempt 2, exit 137\)' "$LOGFILE"; then
  fail am-start-hang-dumpsys-hang-ignore-term "no exit 137 NOTE for both attempts of dumpsys window"
elif [ "$(grep -c '^shell am force-stop org.synchz.focusgarden' "$WORK/calls")" \
     -ne $(( 2 * ($(grep -c '^shell pm clear' "$WORK/calls") - 1) )) ]; then
  # Each fresh_app run force-stops the app once before pm clear, and each failed configuration or
  # recording force-stops it once more as cleanup. A recovery force-stop would be one more.
  fail am-start-hang-dumpsys-hang-ignore-term "an app force-stop beyond the first step and the cleanup ran (recovery force-stop)"
else
  echo "ok: am-start-hang-dumpsys-hang-ignore-term: dumpsys window killed with 137 on both attempts, read unavailable, no recovery"
fi

# PR #18 review, unreadable focus in recover_foreground: recover_foreground fails closed when its focus read is unavailable. Every configuration
# FAILED and every recording a WARNING with the reason; after the unreadable read no BACK key event and no
# activity start (am start -n from recover_foreground, am start -W from fresh_app) runs. <backs> is the
# number of BACK presses (and am start -n calls) the launcher rounds before the unreadable read cause.
# The diagnostics are collected once per configuration and recording, by config_failed and
# record_completed, and name the reason.
recover_unreadable_checks() {
  local mode="$1" cause="$2" backs="$3" reason bad="" n f
  reason="focused window unreadable in recover_foreground ($cause)"
  check_fresh_fail "$mode" "$reason"
  n="$(grep -c '^shell input keyevent KEYCODE_BACK' "$WORK/calls" || true)"
  if [ "$n" -ne "$backs" ]; then
    bad="$n BACK key events, expected $backs (none after the unreadable read)"
  elif [ "$(grep -c '^shell am start -n' "$WORK/calls" || true)" -ne "$backs" ]; then
    bad="$(grep -c '^shell am start -n' "$WORK/calls" || true) am start -n calls, expected $backs (none after the unreadable read)"
  elif grep -q '^shell am start -W' "$WORK/calls"; then
    bad="fresh_app started the activity after recover_foreground failed"
  elif ! grep -qF "ERROR: $reason; not pressing BACK and not starting the activity" "$LOGFILE"; then
    bad="no ERROR naming the unreadable focus"
  elif grep -qF "app still not focused after recovery" "$LOGFILE"; then
    bad="the unreadable read was reported as an app that is not focused"
  elif ls "$OUTDIR"/fake-diag-*-fresh.txt "$OUTDIR"/fake-diag-*-focus-unreadable.txt >/dev/null 2>&1; then
    bad="diagnostics were collected twice or under a fresh_app name"
  fi
  for f in light-focus dark-focus font2-focus font2-landscape-focus record-animated record-reduced-motion; do
    [ -n "$bad" ] && break
    if [ ! -f "$OUTDIR/fake-diag-$f.txt" ] || ! grep -qF "== failure reason: $reason" "$OUTDIR/fake-diag-$f.txt"; then
      bad="diagnostics fake-diag-$f.txt missing or not naming the reason"
    elif ! grep -qF "diag: fake-diag-$f.txt" "$MANIFEST"; then
      bad="the manifest does not name fake-diag-$f.txt"
    elif [ "$(grep -c "diagnostics written: fake-diag-$f.txt" "$LOGFILE")" -ne 1 ]; then
      bad="fake-diag-$f.txt was collected more than once"
    fi
  done
  if [ -n "$bad" ]; then
    fail "$mode" "$bad"
  else
    echo "ok: $mode: unreadable focus in recover_foreground failed closed after $backs BACK and restart rounds, with no BACK or start after it, diagnostics once each"
  fi
}
recover_unreadable_checks recover-dumpsys-fail "dumpsys window exit 1" 0
recover_unreadable_checks recover-dumpsys-hang "dumpsys window exit 124" 0
if ! grep -qE 'NOTE: adb shell dumpsys window timed out .* \(attempt 2, exit 124\)' "$LOGFILE"; then
  fail recover-dumpsys-hang "dumpsys window was not retried once before the read counted as unavailable"
else
  echo "ok: recover-dumpsys-hang: dumpsys window was retried once before the read counted as unavailable"
fi
recover_unreadable_checks recover-dumpsys-empty "dumpsys window exit 0 with no mCurrentFocus line" 0
# The read fails in round 2 (after one launcher round) and after the last round (after three).
recover_unreadable_checks recover-launcher-1-dumpsys-fail "dumpsys window exit 1" 1
recover_unreadable_checks recover-launcher-3-dumpsys-fail "dumpsys window exit 1" 3

# The other side: the first focus read of the run hangs once and its read-only retry succeeds, so the
# run is ok; and "mCurrentFocus=null" in recover_foreground is an answer that gets BACK and a restart.
check_ok recover-dumpsys-hang-once
if ! grep -qE 'NOTE: adb shell dumpsys window timed out .* \(attempt 1, exit 124\)' "$LOGFILE" \
  || grep -qE 'NOTE: adb shell dumpsys window timed out .* \(attempt 2' "$LOGFILE"; then
  fail recover-dumpsys-hang-once "expected one dumpsys window timeout and a successful retry"
else
  echo "ok: recover-dumpsys-hang-once: the retried focus read in recover_foreground succeeded and the run is ok"
fi
check_ok recover-focus-null-once
if [ "$(grep -c '^shell input keyevent KEYCODE_BACK' "$WORK/calls" || true)" -ne 1 ] \
  || ! grep -qF "NOTE: app is not the focused window (  mCurrentFocus=null); BACK and restart, round 1 of 3" "$LOGFILE"; then
  fail recover-focus-null-once "mCurrentFocus=null in recover_foreground did not get one BACK and restart"
else
  echo "ok: recover-focus-null-once: mCurrentFocus=null in recover_foreground got BACK and a restart, and the run is ok"
fi

# B01 (PR #24 review): recover_foreground meets a System UI ANR dialog and dismiss_system_dialog taps
# "Close app" (aerr_close, centre 200 230 in the fake dialog dump). The focus read after the tap is
# read_focus. When it is unavailable the state is unknown: FAILED (WARNING for a recording) with the
# reason, no activity start, BACK or force-stop of System UI after it, diagnostics once each.
DIALOG_TAP="shell input tap 200 230"

# dialog_config_unreadable_checks <mode> <cause>: the dialog comes up in every configuration, every
# recording and the final portrait wait, so nothing reaches an activity start: the only am start calls
# that could appear are the ones after an unreadable read.
dialog_config_unreadable_checks() {
  local mode="$1" cause="$2" reason bad="" n f
  reason="focused window unreadable after tapping Close app on a system dialog ($cause)"
  check_fresh_fail "$mode" "$reason"
  n="$(grep -cxF "$DIALOG_TAP" "$WORK/calls" || true)"
  # 4 configurations, 2 recordings and the final portrait wait each tap Close app once.
  if [ "$n" -ne 7 ]; then
    bad="$n taps on Close app, expected 7"
  elif grep -q '^shell am start' "$WORK/calls"; then
    bad="an activity start ran after the unreadable focus read"
  elif grep -q '^shell input keyevent' "$WORK/calls"; then
    bad="BACK was pressed after the unreadable focus read"
  elif grep -q '^shell am force-stop com.android.systemui' "$WORK/calls"; then
    bad="System UI was force-stopped although its dialog state was unknown"
  elif ! grep -qF "ERROR: $reason; not force-stopping com.android.systemui and not starting the activity" "$LOGFILE"; then
    bad="no ERROR naming the unreadable focus after the tap"
  elif grep -qE 'app still not focused after recovery|dialog still showing|focused window unreadable in recover_foreground' "$LOGFILE"; then
    bad="the unreadable read after the tap was reported as something else"
  elif grep -qF "landscape attempt" "$LOGFILE"; then
    bad="a landscape attempt ran although fresh_app failed"
  elif ls "$OUTDIR"/fake-diag-*-fresh.txt "$OUTDIR"/fake-diag-*-focus-unreadable.txt "$OUTDIR"/fake-diag-app-fault.txt >/dev/null 2>&1; then
    bad="diagnostics were collected under a fresh_app or app fault name"
  fi
  for f in light-focus dark-focus font2-focus font2-landscape-focus record-animated record-reduced-motion final-portrait; do
    [ -n "$bad" ] && break
    if [ ! -f "$OUTDIR/fake-diag-$f.txt" ] || ! grep -qF "== failure reason: $reason" "$OUTDIR/fake-diag-$f.txt"; then
      bad="diagnostics fake-diag-$f.txt missing or not naming the reason"
    elif ! grep -qF "diag: fake-diag-$f.txt" "$MANIFEST"; then
      bad="the manifest does not name fake-diag-$f.txt"
    elif [ "$(grep -c "diagnostics written: fake-diag-$f.txt" "$LOGFILE")" -ne 1 ]; then
      bad="fake-diag-$f.txt was not collected exactly once"
    fi
  done
  if [ -n "$bad" ]; then
    fail "$mode" "$bad"
  else
    echo "ok: $mode: unreadable focus after tapping Close app failed closed, no start, BACK or System UI force-stop after it, diagnostics once each"
  fi
}
dialog_config_unreadable_checks dialog-config-dumpsys-fail "dumpsys window exit 1"
dialog_config_unreadable_checks dialog-config-dumpsys-hang "dumpsys window exit 124"
if [ "$(grep -cE 'NOTE: adb shell dumpsys window timed out .* \(attempt 2, exit 124\)' "$LOGFILE")" -ne 7 ]; then
  fail dialog-config-dumpsys-hang "the read after each tap was not retried once before it counted as unavailable"
else
  echo "ok: dialog-config-dumpsys-hang: the read after each tap was retried once before it counted as unavailable"
fi
dialog_config_unreadable_checks dialog-config-dumpsys-hang-ignore-term "dumpsys window exit 124"
if [ "$(grep -cE 'NOTE: adb shell dumpsys window timed out .* \(attempt 2, exit 137\)' "$LOGFILE")" -ne 7 ]; then
  fail dialog-config-dumpsys-hang-ignore-term "no exit 137 NOTE for the retried read after each tap"
else
  echo "ok: dialog-config-dumpsys-hang-ignore-term: the read after each tap was killed with 137 on both attempts"
fi
dialog_config_unreadable_checks dialog-config-dumpsys-blank "dumpsys window exit 0 with no mCurrentFocus line"
dialog_config_unreadable_checks dialog-config-dumpsys-empty "dumpsys window exit 0 with no mCurrentFocus line"

# dialog_landscape_unreadable_checks <mode> <cause>: the dialog comes up once, in wait_orientation during
# the first landscape attempt of font2-landscape. Only that configuration fails; ensure_orientation
# stops at FOCUS_UNREADABLE (no attempt 2, no further rotation call) and nothing starts the activity or
# force-stops System UI between the tap and the cleanup force-stop of the app in config_failed.
dialog_landscape_unreadable_checks() {
  local mode="$1" cause="$2" reason bad="" c
  reason="focused window unreadable after tapping Close app on a system dialog ($cause)"
  run_mode "$mode" || return 0
  [ "$STATUS" -eq 0 ] || bad="exit $STATUS, expected 0 (the portrait configurations have screenshots)"
  for c in light dark font2; do
    [ -n "$bad" ] && break
    grep -qE -- "^  - $c: ok \(" "$MANIFEST" || bad="$c is not ok"
  done
  for c in animated reduced-motion; do
    [ -n "$bad" ] && break
    grep -qF -- "completed recording $c: ok" "$MANIFEST" || bad="recording $c is not ok"
  done
  if [ -n "$bad" ]; then :
  elif ! grep -qF -- "  - font2-landscape: FAILED ($reason; landscape expected" "$MANIFEST"; then
    bad="font2-landscape is not FAILED with '$reason'"
  elif grep -qE -- "^  - font2-landscape (idle|running)?:? ?ok" "$MANIFEST" || ls "$OUTDIR"/fake-font2-landscape-*.png >/dev/null 2>&1; then
    bad="font2-landscape has an ok result or kept screenshots"
  elif [ "$(grep -cxF "$DIALOG_TAP" "$WORK/calls" || true)" -ne 1 ]; then
    bad="expected exactly one tap on Close app"
  elif grep -qF "landscape attempt" "$LOGFILE"; then
    bad="ensure_orientation logged a failed landscape attempt (it should stop at FOCUS_UNREADABLE)"
  elif ! awk -v tap="$DIALOG_TAP" '$0 == tap { after = 1; next }
            after && /^shell am force-stop org.synchz.focusgarden/ { after = 0; done = 1; next }
            after && (/^shell am start/ || /^shell am force-stop com.android.systemui/ || /user-rotation/ || /^shell input keyevent/) { bad = 1 }
            END { exit (bad || !done) }' "$WORK/calls"; then
    bad="a start, BACK, rotation call or System UI force-stop ran between the unreadable read and the cleanup"
  elif ! grep -qF "ERROR: $reason; not force-stopping com.android.systemui and not starting the activity" "$LOGFILE"; then
    bad="no ERROR naming the unreadable focus after the tap"
  elif [ ! -f "$OUTDIR/fake-diag-font2-landscape-focus.txt" ] \
    || ! grep -qF "== failure reason: $reason" "$OUTDIR/fake-diag-font2-landscape-focus.txt"; then
    bad="diagnostics fake-diag-font2-landscape-focus.txt missing or not naming the reason"
  elif [ "$(grep -c 'diagnostics written: fake-diag-font2-landscape' "$LOGFILE")" -ne 1 ]; then
    bad="font2-landscape diagnostics were not collected exactly once"
  fi
  if [ -n "$bad" ]; then
    fail "$mode" "$bad"; cat "$MANIFEST"
  else
    echo "ok: $mode: unreadable focus after tapping Close app in wait_orientation stopped the landscape attempts, FAILED, no start or System UI force-stop, diagnostics once"
  fi
}
dialog_landscape_unreadable_checks dialog-landscape-dumpsys-fail "dumpsys window exit 1"
dialog_landscape_unreadable_checks dialog-landscape-dumpsys-hang "dumpsys window exit 124"
dialog_landscape_unreadable_checks dialog-landscape-dumpsys-blank "dumpsys window exit 0 with no mCurrentFocus line"
dialog_landscape_unreadable_checks dialog-landscape-dumpsys-empty "dumpsys window exit 0 with no mCurrentFocus line"

# The caller in fresh_app: the first am start -W hangs with the dialog in focus, the tap is followed by
# an unreadable read. light is FAILED with the reason, without the recovery force-stop of the app, a
# System UI force-stop or a second am start -W; the other configurations and the recordings are ok.
dialog_start_unreadable_checks() {
  local mode="$1" cause="$2" reason bad="" c
  reason="focused window unreadable after tapping Close app on a system dialog ($cause)"
  run_mode "$mode" || return 0
  for c in dark font2 font2-landscape; do
    [ -n "$bad" ] && break
    grep -qE -- "^  - $c: ok \(" "$MANIFEST" || bad="$c is not ok"
  done
  if [ -n "$bad" ]; then :
  elif ! grep -qF -- "  - light: FAILED ($reason; portrait expected" "$MANIFEST"; then
    bad="light is not FAILED with '$reason'"
  elif [ "$(grep -c '^shell am start -W' "$WORK/calls")" -ne $(( $(grep -c '^shell pm clear' "$WORK/calls") - 1 )) ]; then
    bad="a second am start -W ran after the unreadable read"
  elif grep -qF "force-stopping the app and starting it once more" "$LOGFILE"; then
    bad="fresh_app ran the recovery after the unreadable read"
  elif grep -q '^shell am force-stop com.android.systemui' "$WORK/calls"; then
    bad="System UI was force-stopped although its dialog state was unknown"
  elif ! grep -qF "ERROR: $reason after the timed out am start -W; not force-stopping and not starting again" "$LOGFILE"; then
    bad="no ERROR from fresh_app naming the unreadable focus"
  elif grep -qF "with the app's own ANR or crash dialog in focus" "$LOGFILE"; then
    bad="the unreadable read was reported as an app fault"
  elif [ ! -f "$OUTDIR/fake-diag-light-focus.txt" ] || ! grep -qF "== failure reason: $reason" "$OUTDIR/fake-diag-light-focus.txt" \
    || [ "$(grep -c 'diagnostics written: fake-diag-light' "$LOGFILE")" -ne 1 ]; then
    bad="light diagnostics missing, not naming the reason or not collected exactly once"
  fi
  if [ -n "$bad" ]; then
    fail "$mode" "$bad"; cat "$MANIFEST"
  else
    echo "ok: $mode: unreadable focus after tapping Close app in fresh_app failed light closed, no recovery or System UI force-stop, diagnostics once"
  fi
}
dialog_start_unreadable_checks dialog-start-dumpsys-fail "dumpsys window exit 1"

# The other sides: the tap closes the dialog and the read confirms it (another window in focus, or
# "mCurrentFocus=null"), so recover_foreground starts the activity and the run is ok, without a System
# UI force-stop; or the read confirms the dialog is still there and System UI is force-stopped as before.
check_ok dialog-config-dismissed
taps="$(grep -cxF "$DIALOG_TAP" "$WORK/calls" || true)"
if [ "$taps" -lt 6 ] || ! grep -qF "NOTE: dismissing system dialog (com.android.systemui) by tapping aerr_close" "$LOGFILE"; then
  fail dialog-config-dismissed "the dialog was not tapped in every configuration and recording"
elif grep -q '^shell am force-stop com.android.systemui' "$WORK/calls" || grep -qF "dialog still showing" "$LOGFILE"; then
  fail dialog-config-dismissed "System UI was force-stopped after a confirmed dismissal"
elif ! awk -v tap="$DIALOG_TAP" '$0 == tap { if (pending) bad = 1; pending = 1; next }
            pending && /^shell am start -n/ { pending = 0 } END { exit (bad || pending) }' "$WORK/calls"; then
  fail dialog-config-dismissed "recover_foreground did not start the activity after each confirmed dismissal"
else
  echo "ok: dialog-config-dismissed: a confirmed dismissal let recover_foreground start the activity, no System UI force-stop, run ok"
fi
check_ok dialog-config-focus-null
if grep -q '^shell am force-stop com.android.systemui' "$WORK/calls" || grep -qF "focused window unreadable" "$LOGFILE"; then
  fail dialog-config-focus-null "mCurrentFocus=null after the tap was not treated as a dismissal"
else
  echo "ok: dialog-config-focus-null: mCurrentFocus=null after the tap counts as dismissed and the run is ok"
fi
check_ok dialog-config-stays
taps="$(grep -cxF "$DIALOG_TAP" "$WORK/calls" || true)"
if [ "$(grep -c '^shell am force-stop com.android.systemui' "$WORK/calls")" -ne "$taps" ] || [ "$taps" -lt 6 ]; then
  fail dialog-config-stays "System UI was not force-stopped once per tap ($taps taps)"
elif ! grep -qF "NOTE: dialog still showing after tapping aerr_close" "$LOGFILE" \
  || ! grep -qF "NOTE: force-stopping com.android.systemui to clear its dialog" "$LOGFILE"; then
  fail dialog-config-stays "no NOTE for the dialog that stayed and its force-stop"
else
  echo "ok: dialog-config-stays: a dialog confirmed still present was force-stopped and the run is ok"
fi

# Kill path: a call that ignores SIGTERM is ended by the SIGKILL of "timeout -k" (exit 137), which counts
# as a timeout. First the fake on its own, then through the wrapper.
rc=0
env FAKE_WORK="$WORK" FAKE_MODE=getprop-hang timeout -k 1 1 "$WORK/bin/adb" shell getprop ro.build.version.sdk || rc=$?
rc2=0
env FAKE_WORK="$WORK" FAKE_MODE=getprop-hang-ignore-term timeout -k 1 1 "$WORK/bin/adb" shell getprop ro.build.version.sdk || rc2=$?
if [ "$rc" -eq 124 ] && [ "$rc2" -eq 137 ]; then
  echo "ok: kill path: a plain hang ends on SIGTERM (124), the SIGTERM-ignoring one only on SIGKILL (137)"
else
  fail kill-path "timeout -k gave $rc (plain, expected 124) and $rc2 (ignoring SIGTERM, expected 137)"
fi
# A read-only call killed with 137: NOTE with exit 137, retried once, the run is still ok.
check_ok getprop-hang-ignore-term
if [ "$(grep -cE 'NOTE: adb shell getprop .* exit 137\)' "$LOGFILE")" -eq 2 ] \
  && grep -qE 'NOTE: adb shell getprop .* \(attempt 2, exit 137\)' "$LOGFILE"; then
  echo "ok: getprop-hang-ignore-term: exit 137 logged as a timeout NOTE and the read-only call retried once"
else
  fail getprop-hang-ignore-term "exit 137 was not treated as a timeout with one retry"
fi
# A no-retry call killed with 137: one NOTE, no retry, and fresh_app fails the configuration.
check_fresh_fail pm-clear-hang-ignore-term "pm clear failed (exit 124)"
if grep -qE 'NOTE: adb shell pm clear .* \(attempt 2' "$LOGFILE"; then
  fail pm-clear-hang-ignore-term "pm clear was retried after exit 137"
elif ! grep -qE 'NOTE: adb shell pm clear .* \(attempt 1, exit 137\)' "$LOGFILE"; then
  fail pm-clear-hang-ignore-term "no exit 137 NOTE for pm clear"
else
  echo "ok: pm-clear-hang-ignore-term: pm clear killed with 137, not retried, configurations FAILED"
fi
check_fresh_fail am-start-hang-ignore-term "am start -W failed twice (exit 124)"
am_start_retry_checks am-start-hang-ignore-term 137

# N04: only the read-only allowlist in the wrapper is retried; every state changing or unlisted call is not.
if bash -c '
  set -e
  eval "$(sed -n "/^adb_read_only() {/,/^}/p" "$1")"
  for c in "exec-out screencap -p" "pull /sdcard/x y" "logcat -d -b main -t 400" \
           "shell uiautomator dump /sdcard/window_dump.xml" "shell dumpsys window" \
           "shell dumpsys activity activities" "shell getprop ro.build.version.sdk" "shell wm size" \
           "shell settings get system font_scale" "shell cmd uimode night" "shell cat /proc/version"; do
    adb_read_only $c || { echo "not retried: $c"; exit 1; }
  done
  for c in "shell input tap 1 2" "shell input swipe 1 2 3 4 400" "shell input keyevent KEYCODE_BACK" \
           "shell input text x" "shell am force-stop p" "shell am start -n a" "shell am start -W -n a" \
           "shell pm clear p" "shell settings put system font_scale 1.0" "shell wm user-rotation lock 1" \
           "shell wm user-rotation free" "shell cmd window user-rotation lock 1" "shell cmd uimode night yes" \
           "shell cmd uimode night no" "shell wm size 1080x1920" "install -r a.apk" "shell rm -f /sdcard/v" \
           "shell screenrecord --time-limit 180 /sdcard/v" "shell pkill -2 screenrecord" "logcat" \
           "shell unlisted-command"; do
    if adb_read_only $c; then echo "retried: $c"; exit 1; fi
  done
' _ "$SCRIPT"; then
  echo "ok: adb_read_only allows the read-only calls only"
else
  fail adb_read_only "wrong classification"
fi

if [ "$failures" -ne 0 ]; then
  echo "test-capture-screens: $failures failure(s)"
  exit 1
fi
echo "test-capture-screens: all scenarios passed"
