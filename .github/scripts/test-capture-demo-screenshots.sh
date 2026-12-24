#!/usr/bin/env bash
# Self test of capture-demo-screenshots.sh without an emulator.
#
# Puts a fake adb first on PATH that answers the calls the script makes and stands in for the
# device's external files directory, then runs the script once per scenario and checks its exit
# status and manifest. Needs bash, python3 (to write PNG files) and coreutils.
set -euo pipefail

SCRIPT="$(cd "$(dirname "$0")" && pwd)/capture-demo-screenshots.sh"
DEVICE_DIR="/sdcard/Android/data/org.synchz.focusgarden/files/fg-screenshots"
WORK="$(mktemp -d)"
trap '[ -n "${KEEP_WORK:-}" ] || rm -rf "$WORK"' EXIT

mkdir -p "$WORK/bin" "$WORK/apk"
touch "$WORK/apk/app.apk" "$WORK/apk/test.apk"

# Three valid PNG files of the same size with different noise (light, dark, a changed light), and
# one of another size.
python3 -I - "$WORK" <<'EOF'
import os, random, struct, sys, zlib
def png(path, w, h, seed):
    rnd = random.Random(seed)
    raw = b"".join(b"\x00" + bytes(rnd.getrandbits(8) for _ in range(w * 3)) for _ in range(h))
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xffffffff)
    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
                + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))
work = sys.argv[1]
png(os.path.join(work, "a.png"), 40, 80, 1)
png(os.path.join(work, "b.png"), 40, 80, 2)
png(os.path.join(work, "c.png"), 40, 80, 3)
png(os.path.join(work, "small.png"), 40, 40, 4)
EOF

cat > "$WORK/bin/adb" <<'EOF'
#!/usr/bin/env bash
# Fake adb. FAKE_MODE: ok, fail-run, missing, not-png, wrong-size, differ, skipped, same-theme,
# stale (rm exits 0 but deletes nothing; old files stay on the device), rm-fail (rm exits 1),
# inspect-fail (the existence check exits 1), inspect-empty (the check prints nothing), and
# skipped-raw / ignored-raw (raw output reports status -4 / -3 and still writes good files).
# Light files are a.png, dark files b.png; differ makes the light files c.png from the second run.
# Every pull is logged to $FAKE_WORK/pulls and every am instrument call to $FAKE_WORK/runs.
set -u
device="$FAKE_WORK/device"
case "$1" in
  wait-for-device|install|uninstall|logcat) exit 0 ;;
  exec-out) printf 'screen'; exit 0 ;;
  pull)
    echo "$2" >> "$FAKE_WORK/pulls"
    remote_copy="$device/$(basename "$2")"
    [ -f "$remote_copy" ] || { echo "adb: error: remote object '$2' does not exist" >&2; exit 1; }
    cp "$remote_copy" "$3"; exit 0 ;;
  shell) shift ;;
  *) echo "fake adb: unexpected $*" >&2; exit 1 ;;
esac
case "$1" in
  settings) [ "$2" = "get" ] && echo 0; exit 0 ;;
  getprop) echo "fake-$2"; exit 0 ;;
  wm) echo "Physical $2: fake"; exit 0 ;;
  rm)
    case "$FAKE_MODE" in
      rm-fail) echo "rm: $3: Permission denied" >&2; exit 1 ;;
      stale) exit 0 ;;
    esac
    rm -rf "$device"; exit 0 ;;
  "if [ -e '"*"' ]; then echo PRESENT; else echo ABSENT; fi")
    case "$FAKE_MODE" in
      inspect-fail) echo "adb: device offline" >&2; exit 1 ;;
      inspect-empty) exit 0 ;;
    esac
    if [ -e "$device" ]; then printf 'PRESENT\r\n'; else printf 'ABSENT\r\n'; fi
    exit 0 ;;
  am)
    case " $* " in *" -r "*) ;; *) echo "fake adb: am instrument without -r" >&2; exit 1 ;; esac
    runs=$(( $(cat "$FAKE_WORK/runs" 2>/dev/null || echo 0) + 1 ))
    echo "$runs" > "$FAKE_WORK/runs"
    if [ "$FAKE_MODE" = "fail-run" ]; then
      printf 'INSTRUMENTATION_STATUS_CODE: -2\r\nINSTRUMENTATION_RESULT: stream=\r\nThere was 1 failure:\r\nFAILURES!!!\r\nTests run: 2,  Failures: 1\r\n\r\nINSTRUMENTATION_CODE: -1\r\n'; exit 0
    fi
    mkdir -p "$device"
    if [ "$FAKE_MODE" != "skipped" ] && [ "$FAKE_MODE" != "stale" ]; then
      for n in focus-idle-light focus-idle-dark focus-running-light focus-running-dark \
               garden-light garden-dark history-light history-dark; do
        src="$FAKE_WORK/a.png"
        case "$n" in *-dark) [ "$FAKE_MODE" = "same-theme" ] || src="$FAKE_WORK/b.png" ;; esac
        case "$n" in *-light) [ "$FAKE_MODE" = "differ" ] && [ "$runs" -gt 1 ] && src="$FAKE_WORK/c.png" ;; esac
        cp "$src" "$device/$n.png"
      done
      case "$FAKE_MODE" in
        missing) rm "$device/garden-dark.png" ;;
        not-png) echo "not a png" > "$device/history-light.png" ;;
        wrong-size) cp "$FAKE_WORK/small.png" "$device/history-dark.png" ;;
      esac
    fi
    code=0
    case "$FAKE_MODE" in skipped-raw) code=-4 ;; ignored-raw) code=-3 ;; esac
    for t in captureLight captureDark; do
      printf 'INSTRUMENTATION_STATUS: class=org.synchz.focusgarden.DemoScreenshotTest\r\n'
      printf 'INSTRUMENTATION_STATUS: current=1\r\nINSTRUMENTATION_STATUS: id=AndroidJUnitRunner\r\n'
      printf 'INSTRUMENTATION_STATUS: numtests=2\r\nINSTRUMENTATION_STATUS: stream=\r\n'
      printf 'INSTRUMENTATION_STATUS: test=%s\r\nINSTRUMENTATION_STATUS_CODE: 1\r\n' "$t"
      printf 'INSTRUMENTATION_STATUS: test=%s\r\nINSTRUMENTATION_STATUS_CODE: %s\r\n' "$t" "$code"
    done
    printf 'INSTRUMENTATION_RESULT: stream=\r\n\r\nTime: 1.0\r\n\r\nOK (2 tests)\r\n\r\n\r\nINSTRUMENTATION_CODE: -1\r\n'
    exit 0 ;;
esac
echo "fake adb: unexpected shell $*" >&2; exit 1
EOF
chmod +x "$WORK/bin/adb"

failures=0

# scenario <mode> <expected exit: 0 or 1> <text the manifest must contain> [extra env...]
scenario() {
  local mode="$1" expected="$2" needle="$3"
  shift 3
  local out="$WORK/out-$mode-$expected" status
  rm -rf "$WORK/device" "$WORK/runs"
  rm -f "$WORK/pulls"
  case "$mode" in
    stale|rm-fail|inspect-fail|inspect-empty)
      # Stale files that would pass every file check (distinct light and dark of one size): only
      # the delete and absence check can keep them out.
      mkdir -p "$WORK/device"
      for n in focus-idle-light focus-idle-dark focus-running-light focus-running-dark \
               garden-light garden-dark history-light history-dark; do
        case "$n" in *-dark) cp "$WORK/b.png" "$WORK/device/$n.png" ;; *) cp "$WORK/a.png" "$WORK/device/$n.png" ;; esac
      done
      ;;
  esac
  set +e
  env PATH="$WORK/bin:$PATH" FAKE_WORK="$WORK" FAKE_MODE="$mode" MIN_BYTES=1000 "$@" \
    bash "$SCRIPT" "$WORK/apk/app.apk" "$WORK/apk/test.apk" "$out" > "$WORK/log-$mode" 2>&1
  status=$?
  set -e
  [ "$status" -ne 0 ] && status=1
  if [ "$status" -ne "$expected" ]; then
    echo "FAIL: $mode: exit $status, expected $expected"
    tail -n 20 "$WORK/log-$mode"
    failures=$((failures + 1))
  elif ! grep -qF -- "$needle" "$out/manifest.txt"; then
    echo "FAIL: $mode: manifest lacks '$needle'"
    cat "$out/manifest.txt"
    failures=$((failures + 1))
  elif [ "$expected" -eq 1 ] && grep -qF "RESULT: OK" "$WORK/log-$mode" "$out/manifest.txt"; then
    echo "FAIL: $mode: failed run printed RESULT: OK"
    failures=$((failures + 1))
  else
    echo "ok: $mode exits $expected and the manifest has '$needle'"
  fi
}

# fail_closed <mode> <needle>: the run must fail before any test run or pull, with no PNG in the
# output folder and no RESULT: OK.
fail_closed() {
  local mode="$1" needle="$2" out="$WORK/out-$1-1"
  scenario "$mode" 1 "$needle"
  if [ -e "$WORK/runs" ]; then
    echo "FAIL: $mode: the test ran although the device folder was not confirmed absent"
    failures=$((failures + 1))
  fi
  if [ -s "$WORK/pulls" ]; then
    echo "FAIL: $mode: stale files were pulled: $(tr '\n' ' ' < "$WORK/pulls")"
    failures=$((failures + 1))
  fi
  if compgen -G "$out/*.png" > /dev/null; then
    echo "FAIL: $mode: PNG files are in the output folder"
    failures=$((failures + 1))
  fi
}

scenario ok 0 "repeat check: second run produced byte-identical files"
scenario ok 0 "RESULT: OK"
scenario ok 0 "repeat check: not run" REPEAT_CHECK=0
scenario differ 0 "WARNING: repeat check: second run differs in: focus-idle-light.png"
scenario differ 1 "RESULT: FAILED" STRICT_REPEAT=1
scenario fail-run 1 "FAILED: first test run"
scenario skipped 1 "FAILED: first could not pull focus-idle-light.png"
scenario missing 1 "FAILED: first could not pull garden-dark.png"
scenario not-png 1 "FAILED (not a PNG)"
scenario wrong-size 1 "FAILED: the screenshots do not all have the same pixel size"
scenario ok 1 "FAILED (smaller than" MIN_BYTES=100000000
fail_closed stale "FAILED: first could not delete $DEVICE_DIR before the run (check answered 'PRESENT', not ABSENT)"
fail_closed rm-fail "FAILED: first could not delete $DEVICE_DIR before the run (rm failed or timed out)"
fail_closed inspect-fail "FAILED: first could not check that $DEVICE_DIR is gone"
fail_closed inspect-empty "check answered '<empty>', not ABSENT"
scenario skipped-raw 1 "FAILED: first tests were skipped or ignored"
scenario ignored-raw 1 "FAILED: first tests were skipped or ignored"
scenario same-theme 1 "FAILED: garden-light.png and garden-dark.png are identical"

# The eight files of a good run are all there and are the pulled PNG files.
good="$WORK/out-ok-0"
for n in focus-idle-light focus-idle-dark focus-running-light focus-running-dark \
         garden-light garden-dark history-light history-dark; do
  expected="$WORK/a.png"
  case "$n" in *-dark) expected="$WORK/b.png" ;; esac
  if ! cmp -s "$good/$n.png" "$expected"; then
    echo "FAIL: ok: $n.png missing or not the device file"
    failures=$((failures + 1))
  fi
done

# skip_marker on its own: skip markers without the word "assumption" are caught, passing output is not.
# shellcheck source=/dev/null
source <(sed -n '/^skip_marker() {/,/^}/p' "$SCRIPT")
for text in 'INSTRUMENTATION_STATUS_CODE: -4' 'INSTRUMENTATION_STATUS_CODE: -3' \
            'OK (2 tests, 1 skipped)' 'Tests run: 2, Failures: 0, Ignored: 1' '2 tests ignored' \
            'org.junit.AssumptionViolatedException: got: <false>' 'Assume.assumeTrue failed'; do
  if ! skip_marker <<<"$text" > /dev/null; then
    echo "FAIL: skip_marker missed: $text"
    failures=$((failures + 1))
  fi
done
for text in 'OK (2 tests)' 'INSTRUMENTATION_STATUS_CODE: 0' 'INSTRUMENTATION_STATUS_CODE: -1' \
            'INSTRUMENTATION_CODE: -1' 'Tests run: 2, Failures: 0, Ignored: 0' 'OK (2 tests, 0 skipped)' \
            '1 file pulled, 0 skipped.' 'INSTRUMENTATION_STATUS: test=captureLight'; do
  if skip_marker <<<"$text" > /dev/null; then
    echo "FAIL: skip_marker flagged passing output: $text"
    failures=$((failures + 1))
  fi
done

if [ "$failures" -ne 0 ]; then
  echo "$failures scenario check(s) failed"
  exit 1
fi
echo "All capture-demo-screenshots.sh scenarios passed"
