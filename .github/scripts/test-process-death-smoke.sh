#!/usr/bin/env bash
# Self test of the ANR and crash dialog handling in process-death-smoke.sh, without an emulator.
#
# Puts a fake adb first on PATH, sources process-death-smoke.sh (which then defines its functions
# and returns before the device flow) and calls dump_ui once per scenario in a subshell. Checks the
# exit status, whether "Close app" was tapped and that the dialog's UI dump and screenshot were kept
# as evidence. A dialog is closed only when its owner is positively another package; this app's
# own dialog, an unknown, unrecognized or contradictory owner and a failed 'dumpsys window' fail.
# Needs bash, python3 and coreutils.
set -euo pipefail

SCRIPT="$(cd "$(dirname "$0")" && pwd)/process-death-smoke.sh"
WORK="$(mktemp -d)"
trap '[ -n "${KEEP_WORK:-}" ] || rm -rf "$WORK"' EXIT
mkdir -p "$WORK/bin" "$WORK/dumps"

# UI dumps. dialog_xml TITLE writes an ANR or crash dialog with that alertTitle (none when empty).
dialog_xml() {
  local title_node=""
  if [ -n "$1" ]; then
    title_node="<node index=\"0\" text=\"$1\" resource-id=\"android:id/alertTitle\" package=\"android\" bounds=\"[100,700][980,800]\" />"
  fi
  cat <<EOF
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
<hierarchy rotation="0"><node index="0" text="" resource-id="" package="android" bounds="[0,0][1080,2400]">
$title_node
<node index="1" text="Close app" resource-id="android:id/aerr_close" package="android" bounds="[100,900][980,1000]" />
<node index="2" text="Wait" resource-id="android:id/aerr_wait" package="android" bounds="[100,1000][980,1100]" />
</node></hierarchy>
EOF
}
cat > "$WORK/dumps/app.xml" <<'EOF'
<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
<hierarchy rotation="0"><node index="0" text="" resource-id="" package="org.synchz.focusgarden" bounds="[0,0][1080,2400]">
<node index="0" text="Start" resource-id="focus_start" package="org.synchz.focusgarden" bounds="[300,1500][780,1650]" />
</node></hierarchy>
EOF

cat > "$WORK/bin/adb" <<'EOF'
#!/usr/bin/env bash
# Fake adb. Each uiautomator dump serves the next file of $FAKE_WORK/sequence (the last one repeats).
# 'dumpsys window' prints $FAKE_WORK/focus, or fails when $FAKE_WORK/dumpsys-fail exists. Calls are
# logged to $FAKE_WORK/calls.
set -u
echo "$*" >> "$FAKE_WORK/calls"
case "$1" in
  logcat) exit 0 ;;
  exec-out) printf 'PNG'; exit 0 ;;
  pull)
    n="$(cat "$FAKE_WORK/served" 2>/dev/null || echo 0)"
    total="$(wc -l < "$FAKE_WORK/sequence")"
    [ "$n" -lt "$total" ] && n=$((n + 1))
    echo "$n" > "$FAKE_WORK/served"
    cp "$(sed -n "${n}p" "$FAKE_WORK/sequence")" "$3"; exit 0 ;;
  shell) shift ;;
  *) echo "fake adb: unexpected $*" >&2; exit 1 ;;
esac
case "$1" in
  uiautomator) exit 0 ;;
  input) echo "$*" >> "$FAKE_WORK/taps"; exit 0 ;;
  dumpsys)
    if [ -e "$FAKE_WORK/dumpsys-fail" ]; then echo "error: device offline" >&2; exit 1; fi
    cat "$FAKE_WORK/focus"; exit 0 ;;
  *) echo "fake adb: unexpected shell $*" >&2; exit 1 ;;
esac
EOF
chmod +x "$WORK/bin/adb"

LAUNCHER_FOCUS='  mCurrentFocus=Window{1a2b u0 Application Not Responding: com.google.android.apps.nexuslauncher}'
APP_ANR_FOCUS='  mCurrentFocus=Window{1a2b u0 Application Not Responding: org.synchz.focusgarden}'
APP_CRASH_FOCUS='  mCurrentFocus=Window{1a2b u0 Application Error: org.synchz.focusgarden}'
PLAIN_FOCUS='  mCurrentFocus=Window{1a2b u0 com.google.android.apps.nexuslauncher/.NexusLauncherActivity}'

failures=0
# run_case NAME EXPECTED_EXIT EXPECTED_TAPS FOCUS TITLE [dumpsys-fail]
run_case() {
  local name="$1" want_exit="$2" want_taps="$3" focus="$4" title="$5" mode="${6:-}"
  local dir="$WORK/case-$name" status taps
  mkdir -p "$dir/out"
  dialog_xml "$title" > "$dir/dialog.xml"
  printf '%s\n%s\n' "$dir/dialog.xml" "$WORK/dumps/app.xml" > "$dir/sequence"
  printf '%s\n' "$focus" > "$dir/focus"
  [ "$mode" = "dumpsys-fail" ] && touch "$dir/dumpsys-fail"
  set +e
  (
    export PATH="$WORK/bin:$PATH" FAKE_WORK="$dir"
    # shellcheck source=/dev/null
    source "$SCRIPT" "$dir/out"
    dump_ui "$dir/out/ui.xml"
  ) > "$dir/stdout" 2>&1
  status=$?
  set -e
  taps="$(grep -c 'aerr\|input tap' "$dir/taps" 2>/dev/null || true)"
  taps="${taps:-0}"
  local problems=""
  [ "$status" -eq "$want_exit" ] || problems+=" exit $status (want $want_exit)"
  [ "$taps" -eq "$want_taps" ] || problems+=" taps $taps (want $want_taps)"
  compgen -G "$dir/out/system-dialog-*.xml" > /dev/null || problems+=" no dialog XML evidence"
  compgen -G "$dir/out/system-dialog-*.png" > /dev/null || problems+=" no dialog screenshot evidence"
  grep -q 'system dialog: verdict=' "$dir/out/process-death-steps.log" || problems+=" no diagnostics in the step log"
  if [ "$want_exit" -ne 0 ] && ! grep -q '^FAIL: ' "$dir/out/process-death-steps.log"; then
    problems+=" no FAIL line"
  fi
  if [ "$want_exit" -eq 0 ] && ! grep -q 'resource-id="focus_start"' "$dir/out/ui.xml"; then
    problems+=" final dump is not the app screen"
  fi
  if [ -n "$problems" ]; then
    echo "FAIL: $name:$problems"
    sed 's/^/    /' "$dir/stdout"
    failures=$((failures + 1))
  else
    echo "ok: $name ($(grep -E '^(FAIL|NOTE): ' "$dir/out/process-death-steps.log" | head -1))"
  fi
}

# An external launcher ANR is closed and the dump taken again.
run_case launcher-anr 0 1 "$LAUNCHER_FOCUS" "Pixel Launcher isn't responding"
run_case launcher-anr-typographic-apostrophe 0 1 "$LAUNCHER_FOCUS" "Pixel Launcher isn’t responding"
run_case other-app-crash 0 1 '  mCurrentFocus=Window{9 u0 Application Error: com.example.other}' "Other keeps stopping"
# This app's own dialogs fail and are not closed.
run_case focus-garden-anr 1 0 "$APP_ANR_FOCUS" "Focus Garden isn't responding"
run_case focus-garden-crash 1 0 "$APP_CRASH_FOCUS" "Focus Garden keeps stopping"
run_case focus-garden-has-stopped 1 0 "$APP_CRASH_FOCUS" "Focus Garden has stopped"
# Unknown ownership fails closed.
run_case missing-package-and-title 1 0 "$PLAIN_FOCUS" ""
run_case unrecognized-package-and-title 1 0 "$PLAIN_FOCUS" "Something went wrong"
run_case no-focus-line 1 0 "WINDOW MANAGER WINDOWS (dumpsys window windows)" "Pixel Launcher isn't responding"
run_case package-without-title 1 0 "$LAUNCHER_FOCUS" ""
run_case package-with-unrecognized-title 1 0 "$LAUNCHER_FOCUS" "Something went wrong"
run_case title-without-package 1 0 "$PLAIN_FOCUS" "Pixel Launcher isn't responding"
run_case dumpsys-window-fails 1 0 "$LAUNCHER_FOCUS" "Pixel Launcher isn't responding" dumpsys-fail
# Contradictory ownership fails closed.
run_case other-package-own-title 1 0 "$LAUNCHER_FOCUS" "Focus Garden isn't responding"
run_case own-package-other-title 1 0 "$APP_ANR_FOCUS" "Pixel Launcher isn't responding"
run_case two-packages "1" 0 "$LAUNCHER_FOCUS
  mCurrentFocus=Window{2 u0 Application Not Responding: com.example.other}" "Pixel Launcher isn't responding"

# No dialog: dump_ui returns at once and never asks dumpsys.
dir="$WORK/case-no-dialog"
mkdir -p "$dir/out"
printf '%s\n' "$WORK/dumps/app.xml" > "$dir/sequence"
if (export PATH="$WORK/bin:$PATH" FAKE_WORK="$dir"; source "$SCRIPT" "$dir/out"; dump_ui "$dir/out/ui.xml") > "$dir/stdout" 2>&1 \
  && ! grep -q dumpsys "$dir/calls" && [ ! -e "$dir/taps" ]; then
  echo "ok: no-dialog"
else
  echo "FAIL: no-dialog"; sed 's/^/    /' "$dir/stdout"; failures=$((failures + 1))
fi

if [ "$failures" -ne 0 ]; then
  echo "test-process-death-smoke: $failures case(s) failed"
  exit 1
fi
echo "test-process-death-smoke: all cases passed"
