#!/usr/bin/env bash
# Demo screenshots (FG-13). Runs against an already booted emulator or device.
#
# Usage: capture-demo-screenshots.sh <app-apk> <test-apk> <outdir>
#
# Installs the debug APK and the instrumented test APK, runs DemoScreenshotTest with the argument
# fgScreenshots=true and pulls the eight PNG files it writes:
#
#   focus-idle-{light,dark}.png  focus-running-{light,dark}.png  garden-{light,dark}.png  history-{light,dark}.png
#
# The test seeds 15 completed sessions into an in-memory Room repository with fake clocks, draws the
# real navigation host in a fixed 400 x 800 dp frame at font scale 1, and asserts each state through
# semantics before it captures. The installed app's database is never touched.
#
# Determinism: the script sets the three animation scales to 0 (the test fails otherwise) and the
# test fails unless the locale is en-US. With REPEAT_CHECK=1 (the default) the test runs a second
# time and the SHA-256 of every PNG is compared with the first run. A difference is written to the
# manifest as a WARNING; with STRICT_REPEAT=1 it fails the script.
#
# Bounded: every adb call has a timeout (INSTRUMENT_TIMEOUT for one test run, 300 s by default) and
# the whole script stops at DEADLINE seconds (720 by default). A run that fails or times out is
# followed by am force-stop, so it cannot overlap the next one. Before each run the device folder is
# deleted and the device must answer exactly ABSENT to an existence check; a failed delete, a failed
# or empty check, or PRESENT fails the run, so stale files are never pulled. A run whose output shows
# a skipped or ignored test fails too.
#
# Exit status is non-zero when an install or a test run fails, when a light and dark pair is
# identical (the theme was not applied), or when a PNG is missing, is not a
# PNG, is smaller than MIN_BYTES or has a size different from the others. The manifest
# (<outdir>/manifest.txt) records the device, the settings read back, and per file its pixel size,
# byte size and SHA-256. On failure, logcat and a screenshot are kept as <outdir>/diag-*.
#
# On exit the test package and the app are uninstalled, so later steps start from a clean install.
set -euo pipefail

PACKAGE="org.synchz.focusgarden"
TEST_PACKAGE="${PACKAGE}.test"
RUNNER="${TEST_PACKAGE}/androidx.test.runner.AndroidJUnitRunner"
TEST_CLASS="${PACKAGE}.DemoScreenshotTest"
DEVICE_DIR="/sdcard/Android/data/${PACKAGE}/files/fg-screenshots"
NAMES=(
  focus-idle-light focus-idle-dark
  focus-running-light focus-running-dark
  garden-light garden-dark
  history-light history-dark
)

APK="${1:?usage: capture-demo-screenshots.sh <app-apk> <test-apk> <outdir>}"
TEST_APK="${2:?usage: capture-demo-screenshots.sh <app-apk> <test-apk> <outdir>}"
OUT="${3:?usage: capture-demo-screenshots.sh <app-apk> <test-apk> <outdir>}"
REPEAT_CHECK="${REPEAT_CHECK:-1}"
STRICT_REPEAT="${STRICT_REPEAT:-0}"
INSTRUMENT_TIMEOUT="${INSTRUMENT_TIMEOUT:-300}"
DEADLINE="${DEADLINE:-720}"
MIN_BYTES="${MIN_BYTES:-4096}"

START_SECONDS="$SECONDS"
MANIFEST="$OUT/manifest.txt"

for f in "$APK" "$TEST_APK"; do
  [ -f "$f" ] || { echo "FAIL: $f not found" >&2; exit 1; }
done
mkdir -p "$OUT"
rm -f "$OUT"/*.png "$MANIFEST"

log() { echo "$*" | tee -a "$MANIFEST"; }

# Seconds left before DEADLINE, at least 1, capped at the given value.
remaining() {
  local left=$((DEADLINE - (SECONDS - START_SECONDS)))
  [ "$left" -lt 1 ] && left=1
  [ "$left" -gt "$1" ] && left="$1"
  echo "$left"
}

# adb with a timeout bounded by the deadline: adb_t <max seconds> <adb args...>
adb_t() {
  local max="$1"
  shift
  if [ $((SECONDS - START_SECONDS)) -ge "$DEADLINE" ]; then
    echo "FAIL: deadline of ${DEADLINE}s reached before: adb $*" >&2
    return 124
  fi
  timeout "$(remaining "$max")" adb "$@"
}

diagnose() {
  local tag="$1"
  adb_t 30 logcat -d > "$OUT/diag-$tag-logcat.txt" 2>/dev/null || true
  adb_t 30 exec-out screencap -p > "$OUT/diag-$tag-screen.png" 2>/dev/null || true
  log "  diagnostics: diag-$tag-logcat.txt, diag-$tag-screen.png"
}

cleanup() {
  adb_t 60 uninstall "$TEST_PACKAGE" >/dev/null 2>&1 || true
  adb_t 60 uninstall "$PACKAGE" >/dev/null 2>&1 || true
}
trap cleanup EXIT

# PNG pixel size from the IHDR chunk (bytes 16 to 23), as "<width>x<height>". Empty if not a PNG.
png_size() {
  local file="$1" sig w h
  sig="$(head -c 8 "$file" | od -An -tx1 | tr -d ' \n')"
  [ "$sig" = "89504e470d0a1a0a" ] || return 0
  w=$((16#$(dd if="$file" bs=1 skip=16 count=4 2>/dev/null | od -An -tx1 | tr -d ' \n')))
  h=$((16#$(dd if="$file" bs=1 skip=20 count=4 2>/dev/null | od -An -tx1 | tr -d ' \n')))
  echo "${w}x${h}"
}

# Prints the first line of instrumentation output (stdin) that shows a skipped or ignored test and
# returns 0, or returns 1 when there is none. Markers: raw status codes -3 (ignored) and -4
# (assumption failure), Assume or AssumptionViolatedException text, and "skipped" or "ignored" with a
# count other than 0 (for example "OK (2 tests, 1 skipped)"; "0 skipped" and "Ignored: 0" do not count).
skip_marker() {
  sed -E -e 's/(^|[^0-9])0 (skipped|ignored)//Ig' -e 's/(skipped|ignored):? *0([^0-9]|$)//Ig' |
    grep -m1 -iE '^INSTRUMENTATION_STATUS_CODE: *-(3|4)$|assum|skipped|ignored'
}

# One test run into <dir>. Returns non-zero when the run or a pull fails.
run_capture() {
  local dir="$1" label="$2" output
  mkdir -p "$dir"
  # Stale files from an earlier run must never be pulled: the folder has to be gone. Fail closed:
  # a failed or timed-out rm, a failed probe, or any answer other than exactly ABSENT stops the run.
  if ! adb_t 30 shell rm -rf "$DEVICE_DIR"; then
    log "FAILED: $label could not delete $DEVICE_DIR before the run (rm failed or timed out)"
    return 1
  fi
  local probe
  # One argument, so the device shell evaluates the test; DEVICE_DIR has no quote or space.
  if ! probe="$(adb_t 30 shell "if [ -e '$DEVICE_DIR' ]; then echo PRESENT; else echo ABSENT; fi")"; then
    log "FAILED: $label could not check that $DEVICE_DIR is gone (adb failed or timed out)"
    return 1
  fi
  probe="$(tr -d '\r' <<<"$probe" | sed -e 's/^[[:space:]]*//' -e 's/[[:space:]]*$//' | sed '/^$/d')"
  if [ "$probe" != "ABSENT" ]; then
    log "FAILED: $label could not delete $DEVICE_DIR before the run (check answered '${probe:-<empty>}', not ABSENT)"
    return 1
  fi
  adb_t 30 logcat -c || true
  # -r (raw) prints a status block per test, so a skipped or ignored test is visible.
  set +e
  output="$(adb_t "$INSTRUMENT_TIMEOUT" shell am instrument -w -r \
    -e class "$TEST_CLASS" -e fgScreenshots true "$RUNNER" 2>&1 | tr -d '\r')"
  local status=$?
  set -e
  printf '%s\n' "$output" > "$OUT/instrumentation-$label.txt"
  echo "$output"
  if [ "$status" -ne 0 ] || ! grep -q '^OK (2 tests)' <<<"$output"; then
    log "FAILED: $label test run (exit $status), see instrumentation-$label.txt"
    # A run stopped by the timeout keeps going on the device: stop it before anything else runs.
    adb_t 30 shell am force-stop "$PACKAGE" || true
    diagnose "$label"
    return 1
  fi
  # A skipped test also prints OK. The absent-folder check above already keeps stale files out (a
  # skipped run has nothing to pull); this names the cause.
  local marker
  if marker="$(skip_marker <<<"$output")"; then
    log "FAILED: $label tests were skipped or ignored (fgScreenshots not received?): '$marker', see instrumentation-$label.txt"
    return 1
  fi
  local name
  for name in "${NAMES[@]}"; do
    if ! adb_t 60 pull "$DEVICE_DIR/$name.png" "$dir/$name.png" >/dev/null; then
      log "FAILED: $label could not pull $name.png"
      return 1
    fi
  done
}

adb_t 120 wait-for-device
for s in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb_t 30 shell settings put global "$s" 0
done

log "Focus Garden demo screenshots"
log "revision: ${GITHUB_SHA:-$(git rev-parse HEAD 2>/dev/null || echo unknown)}"
log "device: $(adb_t 30 shell getprop ro.product.model | tr -d '\r'), API $(adb_t 30 shell getprop ro.build.version.sdk | tr -d '\r')"
log "locale: persist.sys.locale='$(adb_t 30 shell getprop persist.sys.locale | tr -d '\r')' ro.product.locale='$(adb_t 30 shell getprop ro.product.locale | tr -d '\r')'"
log "display: $(adb_t 30 shell wm size | tr -d '\r' | tail -n1), $(adb_t 30 shell wm density | tr -d '\r' | tail -n1)"
for s in window_animation_scale transition_animation_scale animator_duration_scale; do
  log "$s: $(adb_t 30 shell settings get global "$s" | tr -d '\r')"
done
log "frame: 400 x 800 dp, font scale 1, seeded: 15 sessions over 10 days, today 2026-12-21 (UTC)"

adb_t 180 install -r -t "$APK"
adb_t 180 install -r -t "$TEST_APK"

run_capture "$OUT" first || exit 1

status=0
sizes=""
log "files:"
for name in "${NAMES[@]}"; do
  file="$OUT/$name.png"
  bytes="$(stat -c %s "$file")"
  size="$(png_size "$file")"
  sha="$(sha256sum "$file" | cut -d' ' -f1)"
  verdict="ok"
  if [ -z "$size" ]; then
    verdict="FAILED (not a PNG)"
  elif [ "$bytes" -lt "$MIN_BYTES" ]; then
    verdict="FAILED (smaller than $MIN_BYTES bytes)"
  fi
  [ "$verdict" = "ok" ] || status=1
  sizes="$sizes $size"
  log "  - $name.png $size $bytes bytes sha256 $sha $verdict"
done
# A theme that was not applied gives two identical files.
for name in "${NAMES[@]}"; do
  case "$name" in
    *-light)
      base="${name%-light}"
      if [ -f "$OUT/$base-dark.png" ] && cmp -s "$OUT/$name.png" "$OUT/$base-dark.png"; then
        log "FAILED: $base-light.png and $base-dark.png are identical"
        status=1
      fi
      ;;
  esac
done
if [ "$(tr ' ' '\n' <<<"$sizes" | sed '/^$/d' | sort -u | wc -l)" -ne 1 ]; then
  log "FAILED: the screenshots do not all have the same pixel size:$sizes"
  status=1
fi

if [ "$REPEAT_CHECK" = "1" ] && [ "$status" -eq 0 ]; then
  repeat_dir="$(mktemp -d)"
  if run_capture "$repeat_dir" repeat; then
    differ=""
    for name in "${NAMES[@]}"; do
      cmp -s "$OUT/$name.png" "$repeat_dir/$name.png" || differ="$differ $name.png"
    done
    if [ -z "$differ" ]; then
      log "repeat check: second run produced byte-identical files"
    else
      log "WARNING: repeat check: second run differs in:$differ"
      [ "$STRICT_REPEAT" = "1" ] && status=1
    fi
  else
    log "WARNING: repeat check: second run failed"
    [ "$STRICT_REPEAT" = "1" ] && status=1
  fi
  rm -rf "$repeat_dir"
else
  log "repeat check: not run (REPEAT_CHECK=$REPEAT_CHECK, status $status)"
fi

log "elapsed: $((SECONDS - START_SECONDS)) s"
if [ "$status" -ne 0 ]; then
  log "RESULT: FAILED"
  exit 1
fi
log "RESULT: OK"
