#!/usr/bin/env bash
# Emulator gate. Runs inside android-emulator-runner against a booted emulator.
# Every stage runs even when an earlier one failed. Exit code is non-zero if any stage failed.
# Evidence goes to gate-evidence/.
set -u

PACKAGE="org.synchz.focusgarden"
EV="gate-evidence"
mkdir -p "$EV"

declare -A RC

{
  echo "requested api level: ${API_LEVEL:-unknown}"
  echo "ro.build.version.sdk: $(adb shell getprop ro.build.version.sdk | tr -d '\r')"
  echo "ro.build.fingerprint: $(adb shell getprop ro.build.fingerprint | tr -d '\r')"
  echo "ro.product.model: $(adb shell getprop ro.product.model | tr -d '\r')"
} > "$EV/device.txt" 2>&1
cat "$EV/device.txt"

run_stage() {
  local name="$1"; shift
  echo "::group::stage $name"
  "$@"
  RC[$name]=$?
  echo "::endgroup::"
  echo "stage $name exit code: ${RC[$name]}"
}

run_stage launch-smoke bash .github/scripts/launch-smoke.sh app/build/outputs/apk/debug/app-debug.apk "$EV/launch"
run_stage pm-clear adb shell pm clear "$PACKAGE"
run_stage instrumented ./gradlew --continue :app:connectedDebugAndroidTest :core:data:connectedDebugAndroidTest
run_stage reinstall adb install -r app/build/outputs/apk/debug/app-debug.apk
run_stage flow bash .github/scripts/emulator-gate-flow.sh "$EV/flow"

python3 - <<'PY'
import glob, xml.etree.ElementTree as ET
lines, total = [], dict(tests=0, failures=0, errors=0, skipped=0)
for module, root in (("app", "app/build/outputs/androidTest-results"),
                     ("core/data", "core/data/build/outputs/androidTest-results")):
    c = dict(tests=0, failures=0, errors=0, skipped=0)
    files = glob.glob(root + "/**/*.xml", recursive=True)
    for f in files:
        try:
            r = ET.parse(f).getroot()
        except ET.ParseError:
            continue
        for s in ([r] if r.tag == "testsuite" else r.iter("testsuite")):
            for k in c:
                c[k] += int(s.get(k, 0) or 0)
    for k in c:
        total[k] += c[k]
    lines.append("%s: tests=%d failures=%d errors=%d skipped=%d (result files: %d)" % (module, *c.values(), len(files)))
lines.append("total: tests=%d failures=%d errors=%d skipped=%d" % tuple(total.values()))
open("gate-evidence/test-counts.txt", "w").write("\n".join(lines) + "\n")
PY

status=0
for k in launch-smoke pm-clear instrumented reinstall flow; do
  [ "${RC[$k]:-1}" -eq 0 ] || status=1
done
flow_line="$(tail -n 1 "$EV/flow/steps.log" 2>/dev/null || echo 'flow log missing')"
{
  echo "### Emulator gate (API ${API_LEVEL:-?})"
  echo '```'
  cat "$EV/device.txt"
  echo
  cat "$EV/test-counts.txt"
  echo
  for k in launch-smoke pm-clear instrumented reinstall flow; do echo "$k exit code: ${RC[$k]:-not run}"; done
  echo "flow: $flow_line"
  echo '```'
} | tee "$EV/summary.md" >> "${GITHUB_STEP_SUMMARY:-/dev/null}"
exit "$status"
