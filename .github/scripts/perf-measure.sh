#!/bin/bash
set -euo pipefail
OUT=perf-evidence
PKG=org.synchz.focusgarden
adb wait-for-device
{
  echo "device=$(adb shell getprop ro.product.model | tr -d '\r')"
  echo "api=$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
  echo "abi=$(adb shell getprop ro.product.cpu.abi | tr -d '\r')"
  echo "fingerprint=$(adb shell getprop ro.build.fingerprint | tr -d '\r')"
} | tee "$OUT/device.txt"

measure() {
  local label="$1" apk="$2"
  local samples=()
  adb uninstall "$PKG" >/dev/null 2>&1 || true
  adb install -r "$apk" >/dev/null
  # One warm-up launch, discarded.
  adb shell am start -W -n "$PKG/.MainActivity" >/dev/null || adb shell monkey -p "$PKG" 1 >/dev/null
  adb shell am force-stop "$PKG"
  for i in $(seq 1 12); do
    adb shell am force-stop "$PKG"
    sleep 1
    line=$(adb shell am start -W -n "$PKG/.MainActivity" | tr -d '\r' | awk -F': ' '/^TotalTime:/ {print $2}')
    echo "$label launch $i TotalTime=$line"
    samples+=("$line")
    adb shell am force-stop "$PKG"
  done
  python3 - "$label" "$OUT" "${samples[@]}" <<'EOF'
import json, sys
label, out, *s = sys.argv[1:]
vals = [float(x) for x in s if x.strip()]
json.dump({"metrics": [{"name": "coldStartTotalTimeMs", "unit": "ms", "direction": "lower_is_better", "samples": vals}]},
          open(f"{out}/{label}-input.json", "w"), indent=2)
print(label, "samples", vals)
EOF
}

measure baseline "$OUT/baseline.apk"
measure candidate "$OUT/candidate.apk"
