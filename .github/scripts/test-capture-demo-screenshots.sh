#!/usr/bin/env bash
# Self test of capture-demo-screenshots.sh without an emulator.
#
# Puts a fake adb first on PATH that answers the calls the script makes and stands in for the
# device's external files directory, then runs the script once per scenario and checks its exit
# status and manifest. Needs bash, python3 (to write PNG files) and coreutils.
set -euo pipefail

SCRIPT="$(cd "$(dirname "$0")" && pwd)/capture-demo-screenshots.sh"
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
# stale (rm deletes nothing and old files are on the device).
# Light files are a.png, dark files b.png; differ makes the light files c.png from the second run.
set -u
device="$FAKE_WORK/device"
case "$1" in
  wait-for-device|install|uninstall|logcat) exit 0 ;;
  exec-out) printf 'screen'; exit 0 ;;
  pull)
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
  rm) [ "$FAKE_MODE" = "stale" ] || rm -rf "$device"; exit 0 ;;
  ls) [ -e "$device" ] && echo "$3"; exit 0 ;;
  am)
    runs=$(( $(cat "$FAKE_WORK/runs" 2>/dev/null || echo 0) + 1 ))
    echo "$runs" > "$FAKE_WORK/runs"
    if [ "$FAKE_MODE" = "fail-run" ]; then
      printf 'There was 1 failure:\r\nFAILURES!!!\r\nTests run: 2,  Failures: 1\r\n'; exit 0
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
    printf '\r\nTime: 1.0\r\n\r\nOK (2 tests)\r\n\r\n'; exit 0 ;;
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
  if [ "$mode" = "stale" ]; then
    mkdir -p "$WORK/device"
    for n in focus-idle-light focus-idle-dark focus-running-light focus-running-dark \
             garden-light garden-dark history-light history-dark; do
      cp "$WORK/a.png" "$WORK/device/$n.png"
    done
  fi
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
  else
    echo "ok: $mode exits $expected and the manifest has '$needle'"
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
scenario stale 1 "FAILED: first could not delete"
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

if [ "$failures" -ne 0 ]; then
  echo "$failures scenario check(s) failed"
  exit 1
fi
echo "All capture-demo-screenshots.sh scenarios passed"
