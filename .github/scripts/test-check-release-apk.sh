#!/usr/bin/env bash
# Tests check-release-apk.sh without Gradle or an SDK. Each case builds a fake app module (APK,
# mapping.txt) and a fake aapt2 that prints a manifest dump, then expects pass or fail. The clean
# dump is real aapt2 output (`aapt2 dump xmltree --file AndroidManifest.xml` of the FG-07 release
# APK, refreshed for the FG-11 receiver and POST_NOTIFICATIONS, testdata/release-manifest.xmltree.txt);
# each failing case plants one violation in it.
# A failing case prints the errors it produced, so a case that fails for the wrong reason shows.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
SCRIPT="$HERE/check-release-apk.sh"
FIXTURE="$HERE/testdata/release-manifest.xmltree.txt"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

GOOD_MANIFEST="$(cat "$FIXTURE")"
GOOD_MAPPING='org.synchz.focusgarden.FocusGardenApplication -> org.synchz.focusgarden.FocusGardenApplication:
org.synchz.focusgarden.MainActivity -> org.synchz.focusgarden.MainActivity:
org.synchz.focusgarden.core.data.room.FocusDatabase_Impl -> org.synchz.focusgarden.core.data.room.FocusDatabase_Impl:
org.synchz.focusgarden.feature.focus.FocusViewModel -> y2.S:
org.synchz.focusgarden.feature.focus.FocusViewModelKt -> y2.T:'

A='http://schemas.android.com/apk/res/android'

# with <sed script>: the clean manifest edited by sed.
with() { sed -E "$1" <<<"$GOOD_MANIFEST"; }
# before_application <lines>: the clean manifest with <lines> inserted before <application>.
before_application() {
  awk -v add="$1" '/^      E: application / { print add } { print }' <<<"$GOOD_MANIFEST"
}
# app_attr <line>: the clean manifest with an attribute line added to <application>.
app_attr() {
  awk -v add="        A: $A:$1" '{ print } /^      E: application / { print add }' <<<"$GOOD_MANIFEST"
}
# component <lines>: the clean manifest with a component appended inside <application>.
component() { printf '%s\n%s\n' "$GOOD_MANIFEST" "$1"; }

passed=0
failed=0

# run_case <name> <pass|fail> <manifest> [mapping, "-" for none] [setup run in the case dir]
run_case() {
  local name="$1" expect="$2" manifest="$3" mapping="${4:-$GOOD_MAPPING}" setup="${5:-}"
  local dir="$WORK/$name"
  mkdir -p "$dir/app/build/outputs/apk/release" "$dir/app/build/outputs/mapping/release"
  echo "fake apk" > "$dir/app/build/outputs/apk/release/app-release-unsigned.apk"
  [ "$mapping" = "-" ] || printf '%s\n' "$mapping" > "$dir/app/build/outputs/mapping/release/mapping.txt"
  printf '%s\n' "$manifest" > "$dir/manifest.txt"
  cat > "$dir/aapt2" <<EOF
#!/usr/bin/env bash
[ "\$1 \$2 \$3 \$4" = "dump xmltree --file AndroidManifest.xml" ] || exit 2
cat "$dir/manifest.txt"
EOF
  chmod +x "$dir/aapt2"
  [ -z "$setup" ] || (cd "$dir" && eval "$setup")

  local status=0
  (cd "$dir" && AAPT2="$dir/aapt2" "$SCRIPT" app) > "$dir/out.txt" 2>&1 || status=$?
  if { [ "$expect" = pass ] && [ "$status" -eq 0 ]; } || { [ "$expect" = fail ] && [ "$status" -ne 0 ]; }; then
    echo "PASS $name (expected $expect)"
    if [ "$expect" = fail ]; then
      grep '::error::' "$dir/out.txt" | sed 's/^::error::/    error: /' \
        || { echo "    (failed without an ::error:: message)"; failed=$((failed + 1)); passed=$((passed - 1)); }
    fi
    passed=$((passed + 1))
  else
    echo "FAIL $name (expected $expect, exit $status)"
    sed 's/^/    /' "$dir/out.txt"
    failed=$((failed + 1))
  fi
}

run_case clean pass "$GOOD_MANIFEST"

# Permissions.
run_case internet-permission fail "$(before_application "      E: uses-permission (line=16)
        A: $A:name(0x01010003)=\"android.permission.INTERNET\" (Raw: \"android.permission.INTERNET\")")"
run_case network-state-permission-sdk23 fail "$(before_application "      E: uses-permission-sdk-23 (line=16)
        A: $A:name(0x01010003)=\"android.permission.ACCESS_NETWORK_STATE\" (Raw: \"android.permission.ACCESS_NETWORK_STATE\")")"
run_case declared-permission-not-signature fail "$(with 's/protectionLevel\(0x01010009\)=0x00000002/protectionLevel(0x01010009)=0x00000000/')"
run_case allowed-permission-gone fail "$(with '/E: uses-permission \(/,/A: .*:name\(/d')"

# Application attributes.
run_case debuggable fail "$(app_attr 'debuggable(0x0101000f)=true')"
run_case debuggable-resource-ref fail "$(app_attr 'debuggable(0x0101000f)=@0x7f050000')"
run_case test-only fail "$(app_attr 'testOnly(0x01010272)=true')"
run_case cleartext fail "$(app_attr 'usesCleartextTraffic(0x010104ec)=true')"
run_case network-security-config fail "$(app_attr 'networkSecurityConfig(0x01010527)=@0x7f0f0002')"
run_case debuggable-false-is-fine pass "$(app_attr 'debuggable(0x0101000f)=false')"
run_case backup-on fail "$(with 's/allowBackup\(0x01010280\)=false/allowBackup(0x01010280)=true/')"
run_case no-data-extraction-rules fail "$(with '/dataExtractionRules\(/d')"
run_case no-full-backup-content fail "$(with '/fullBackupContent\(/d')"

# Exported components.
run_case exported-provider fail "$(with '/InitializationProvider"/,/exported/ s/exported\(0x01010010\)=false/exported(0x01010010)=true/')"
run_case exported-resource-ref fail "$(with '/MultiInstanceInvalidationService"/,/exported/ s/exported\(0x01010010\)=false/exported(0x01010010)=@0x7f050001/')"
run_case exported-receiver-without-permission fail "$(with '/permission\(0x01010006\)="android.permission.DUMP"/d')"
run_case extra-exported-service fail "$(component "          E: service (line=90)
            A: $A:name(0x01010003)=\"com.example.Leaky\" (Raw: \"com.example.Leaky\")
            A: $A:exported(0x01010010)=true")"
run_case extra-unexported-service pass "$(component "          E: service (line=90)
            A: $A:name(0x01010003)=\"com.example.Private\" (Raw: \"com.example.Private\")
            A: $A:exported(0x01010010)=false")"
run_case exported-unset fail "$(component "          E: service (line=90)
            A: $A:name(0x01010003)=\"com.example.Unset\" (Raw: \"com.example.Unset\")")"
run_case allowed-exported-gone fail "$(with '/MainActivity"/,/exported/ s/exported\(0x01010010\)=true/exported(0x01010010)=false/')"

# aapt2 failures and format changes.
run_case aapt2-fails fail "$GOOD_MANIFEST" "$GOOD_MAPPING" "printf '#!/usr/bin/env bash\nexit 1\n' > aapt2"
run_case aapt2-unknown-format fail "something aapt2 never printed before"

# R8 outputs.
run_case no-mapping fail "$GOOD_MANIFEST" "-"
run_case missing-rules fail "$GOOD_MANIFEST" "$GOOD_MAPPING" \
  "echo '-dontwarn com.example.Missing' > app/build/outputs/mapping/release/missing_rules.txt"
run_case not-obfuscated fail "$GOOD_MANIFEST" \
  "${GOOD_MAPPING/FocusViewModel -> y2.S:/FocusViewModel -> org.synchz.focusgarden.feature.focus.FocusViewModel:}"
run_case room-impl-renamed fail "$GOOD_MANIFEST" \
  "${GOOD_MAPPING/FocusDatabase_Impl -> org.synchz.focusgarden.core.data.room.FocusDatabase_Impl:/FocusDatabase_Impl -> w2.a:}"
run_case room-impl-removed fail "$GOOD_MANIFEST" "$(grep -v FocusDatabase_Impl <<<"$GOOD_MAPPING")"
run_case no-apk fail "$GOOD_MANIFEST" "$GOOD_MAPPING" \
  "rm app/build/outputs/apk/release/app-release-unsigned.apk"

echo "test-check-release-apk: $passed passed, $failed failed"
[ "$failed" -eq 0 ]
