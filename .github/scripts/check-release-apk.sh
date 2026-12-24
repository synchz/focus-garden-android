#!/usr/bin/env bash
# Checks the unsigned release APK that `./gradlew :app:assembleRelease` builds (FG-07).
#
# It reads what is actually packaged, after manifest merging and R8, not the source files:
#   1. The APK and R8's mapping.txt exist, R8 reported no missing rules, R8 obfuscated app code
#      and kept the classes that are loaded by name.
#   2. The packaged manifest: not debuggable, not test-only, backup off with both rule files
#      referenced, no cleartext traffic and no network security config.
#   3. Permissions: every requested permission is in ALLOWED_PERMISSIONS (offline only) and every
#      permission the APK declares is a signature permission.
#   4. Every exported component is in ALLOWED_EXPORTED.
#
# It fails closed: an attribute with any value other than an explicit "false" counts as on, a new
# permission or exported component (even one a library merges in) fails until it is reviewed and
# added here, and an allowlist entry that is no longer in the APK fails too, which also proves the
# parser still understands aapt2's output.
#
# Usage: .github/scripts/check-release-apk.sh [app-module-dir]   (default: app)
# AAPT2 may name the aapt2 binary; otherwise the newest one under $ANDROID_HOME/build-tools is used.
# Its self test is .github/scripts/test-check-release-apk.sh.
set -euo pipefail

APP_DIR="${1:-app}"
APK="$APP_DIR/build/outputs/apk/release/app-release-unsigned.apk"
MAPPING_DIR="$APP_DIR/build/outputs/mapping/release"
MAPPING="$MAPPING_DIR/mapping.txt"

ALLOWED_PERMISSIONS=(
  # Declared (as a signature permission of this app) and requested by androidx.core, which uses it
  # for ContextCompat.registerReceiver(..., RECEIVER_NOT_EXPORTED) below API 33. Not a network or
  # user data permission.
  "org.synchz.focusgarden.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
  # FG-11: the opt-in local completion notification. Asked for at runtime on Android 13 and later
  # only when the user turns the notification on. Not a network or user data permission.
  "android.permission.POST_NOTIFICATIONS"
)

# "<element> <class> <required android:permission, or - for none>"
ALLOWED_EXPORTED=(
  # The launcher entry point.
  "activity org.synchz.focusgarden.MainActivity -"
  # androidx.profileinstaller: callable only by holders of DUMP (adb shell, the system).
  "receiver androidx.profileinstaller.ProfileInstallReceiver android.permission.DUMP"
)

failures=0
fail() {
  echo "::error::$*"
  failures=$((failures + 1))
}
ok() {
  echo "ok: $*"
}

# ---- 1. Build outputs and R8 ---------------------------------------------------------------
[ -s "$APK" ] || { echo "::error::$APK not found. Run ./gradlew :app:assembleRelease first."; exit 1; }
ok "release APK $APK ($(stat -c %s "$APK") bytes)"

if [ -s "$MAPPING" ]; then
  ok "R8 mapping file $MAPPING ($(wc -l < "$MAPPING") lines)"
else
  fail "R8 mapping file $MAPPING is missing or empty"
fi

if [ -e "$MAPPING_DIR/missing_rules.txt" ]; then
  fail "R8 wrote $MAPPING_DIR/missing_rules.txt; add the narrowest rule to app/proguard-rules.pro"
  cat "$MAPPING_DIR/missing_rules.txt"
fi

mapped_name() {
  # Prints what R8 renamed class $1 to, or nothing when the class is not in the mapping.
  { grep -E "^${1//./\\.} -> " "$MAPPING" 2>/dev/null || true; } | head -n1 | sed -E 's/^.* -> (.*):$/\1/'
}

if [ -s "$MAPPING" ]; then
  # Loaded by name: Room finds <Database>_Impl by reflection; Android loads manifest classes.
  for kept in \
    org.synchz.focusgarden.core.data.room.FocusDatabase_Impl \
    org.synchz.focusgarden.MainActivity \
    org.synchz.focusgarden.FocusGardenApplication; do
    renamed="$(mapped_name "$kept")"
    if [ "$renamed" = "$kept" ]; then
      ok "$kept keeps its name"
    else
      if [ -n "$renamed" ]; then what="renamed to $renamed"; else what="removed"; fi
      fail "$kept was $what by R8; it is loaded by name"
    fi
  done
  # Plain app code must be obfuscated; a name kept here means a blanket keep or -dontobfuscate.
  probe=org.synchz.focusgarden.feature.focus.FocusViewModel
  renamed="$(mapped_name "$probe")"
  if [ -n "$renamed" ] && [ "$renamed" != "$probe" ]; then
    ok "R8 obfuscated app code ($probe -> $renamed)"
  else
    fail "$probe was not obfuscated (mapping: '${renamed:-absent}'); check for a broad -keep or -dontobfuscate"
  fi
fi

# ---- Packaged manifest -----------------------------------------------------------------------
if [ -z "${AAPT2:-}" ]; then
  sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  [ -n "$sdk" ] || { echo "::error::Set ANDROID_HOME or AAPT2"; exit 1; }
  newest="$(find "$sdk/build-tools" -mindepth 1 -maxdepth 1 -type d -printf '%f\n' 2>/dev/null | sort -V | tail -n1)"
  AAPT2="$sdk/build-tools/$newest/aapt2"
fi
[ -x "$AAPT2" ] || { echo "::error::aapt2 not found at '$AAPT2'"; exit 1; }

# Stop on an aapt2 failure: an empty dump must never read as "nothing to check".
manifest="$("$AAPT2" dump xmltree --file AndroidManifest.xml "$APK")" \
  || { echo "::error::aapt2 dump xmltree failed for $APK"; exit 1; }

# One line per element of interest: the element, then a tab separated key=value for each attribute
# directly under it ("exported=true", "name=org.example.Foo", "fullBackupContent=@0x7f0f0000").
elements="$(awk '
  function flush(   i, out) {
    if (kind != "") { out = kind; for (i = 1; i <= n; i++) out = out "\t" attrs[i]; print out }
    kind = ""; n = 0
  }
  /^ *E: / {
    ind = index($0, "E:")
    if (kind != "" && ind <= indent) flush()
    if ($0 ~ /^ *E: (application|permission|uses-permission|uses-permission-sdk-23|activity|activity-alias|service|receiver|provider) /) {
      flush(); kind = $2; indent = ind; n = 0
    }
    next
  }
  kind != "" && /^ *A: / && index($0, "A:") == indent + 2 {
    line = $0; sub(/^ *A: /, "", line)
    key = line; sub(/\(0x[0-9a-fA-F]+\)=.*$/, "", key); sub(/=.*$/, "", key); sub(/^.*:/, "", key)
    val = line; sub(/^[^=]*=/, "", val)
    if (val ~ /^"/) { sub(/^"/, "", val); sub(/" \(Raw: .*$/, "", val); sub(/"$/, "", val) }
    attrs[++n] = key "=" val
  }
  END { flush() }
' <<<"$manifest")"

# attr <element line> <key>: prints the value; returns 1 when the attribute is absent.
attr() {
  local field
  IFS=$'\t' read -r -a fields <<<"$1"
  for field in "${fields[@]:1}"; do
    if [ "${field%%=*}" = "$2" ]; then printf '%s' "${field#*=}"; return 0; fi
  done
  return 1
}

# of_kind <regex>: the element lines whose element name matches the regex.
of_kind() {
  awk -F'\t' -v re="^($1)\$" '$1 ~ re' <<<"$elements"
}

# ---- 2. Application attributes ---------------------------------------------------------------
app_line="$(of_kind application)"
if [ "$(grep -c . <<<"$app_line")" -ne 1 ]; then
  fail "expected one <application> element in the packaged manifest (parser out of date?)"
  app_line="application"
fi

# Each must be absent or exactly false; a resource reference or any other value counts as on.
for key in debuggable testOnly usesCleartextTraffic; do
  if value="$(attr "$app_line" "$key")" && [ "$value" != "false" ]; then
    fail "android:$key is '$value' in the release manifest"
  else
    ok "android:$key is off"
  fi
done

if [ "$(attr "$app_line" allowBackup || true)" = "false" ]; then
  ok "android:allowBackup is false"
else
  fail "android:allowBackup is not false in the release manifest"
fi

# allowBackup="false" alone does not stop a device-to-device transfer on API 31+.
for key in dataExtractionRules fullBackupContent; do
  value="$(attr "$app_line" "$key" || true)"
  if [[ "$value" =~ ^@0x[0-9a-fA-F]+$ ]]; then
    ok "android:$key references a resource ($value)"
  else
    fail "android:$key is '${value:-absent}'; it must reference the backup rules XML"
  fi
done

if value="$(attr "$app_line" networkSecurityConfig)"; then
  fail "android:networkSecurityConfig is set ($value); Focus Garden has no network access"
else
  ok "no network security config"
fi

# ---- 3. Permissions --------------------------------------------------------------------------
seen_permissions=()
while IFS= read -r line; do
  [ -n "$line" ] || continue
  name="$(attr "$line" name || true)"
  seen_permissions+=("$name")
  allowed=false
  for a in "${ALLOWED_PERMISSIONS[@]}"; do [ "$name" = "$a" ] && allowed=true; done
  if $allowed; then
    ok "${line%%$'\t'*} $name is allowed"
  else
    fail "${line%%$'\t'*} ${name:-<no name>} is not allowed (Focus Garden is offline only; review and update ALLOWED_PERMISSIONS)"
  fi
done < <(of_kind 'uses-permission|uses-permission-sdk-23')

for a in "${ALLOWED_PERMISSIONS[@]}"; do
  found=false
  for s in "${seen_permissions[@]}"; do [ "$s" = "$a" ] && found=true; done
  $found || fail "allowed permission $a is not in the APK; remove it from ALLOWED_PERMISSIONS (or the parser is out of date)"
done

# A permission the APK declares must be a signature permission (base protection level 2, or 3 for
# signatureOrSystem), or other apps could be granted it.
while IFS= read -r line; do
  [ -n "$line" ] || continue
  name="$(attr "$line" name || true)"
  level="$(attr "$line" protectionLevel || true)"
  if [[ "$level" =~ ^0x[0-9a-fA-F]+$ ]] && [ $((level & 0xf)) -ge 2 ] && [ $((level & 0xf)) -le 3 ]; then
    ok "declared permission $name is signature level ($level)"
  else
    fail "declared permission ${name:-<no name>} has protectionLevel '${level:-absent}', not signature"
  fi
done < <(of_kind permission)

# ---- 4. Exported components ------------------------------------------------------------------
seen_exported=()
components="$(of_kind 'activity|activity-alias|service|receiver|provider')"
[ -n "$components" ] || fail "no components found in the packaged manifest (parser out of date?)"

while IFS= read -r line; do
  [ -n "$line" ] || continue
  kind="${line%%$'\t'*}"
  name="$(attr "$line" name || true)"
  perm="$(attr "$line" permission || true)"
  if ! exported="$(attr "$line" exported)"; then
    fail "$kind ${name:-<no name>} does not set android:exported"
    continue
  fi
  if [ "$exported" = "false" ]; then
    ok "$kind $name is not exported"
    continue
  fi
  entry="$kind $name ${perm:--}"
  allowed=false
  for a in "${ALLOWED_EXPORTED[@]}"; do [ "$entry" = "$a" ] && allowed=true; done
  if $allowed; then
    seen_exported+=("$entry")
    ok "$kind $name is exported (allowed, permission: ${perm:--})"
  else
    fail "$kind $name is exported (exported=$exported, permission: ${perm:--}) and is not in ALLOWED_EXPORTED"
  fi
done <<<"$components"

for a in "${ALLOWED_EXPORTED[@]}"; do
  found=false
  for s in "${seen_exported[@]}"; do [ "$s" = "$a" ] && found=true; done
  $found || fail "allowed exported component '$a' is not in the APK; update ALLOWED_EXPORTED (or the parser is out of date)"
done

if [ "$failures" -gt 0 ]; then
  echo "check-release-apk: $failures failure(s)"
  exit 1
fi
echo "check-release-apk: all checks passed"
