#!/usr/bin/env bash
# Tests for check-architecture.sh. No real Gradle: each Gradle case uses a fake gradlew script.
# Each case works on a temporary copy of the build files and source trees.
set -euo pipefail

REPO="$(cd "$(dirname "$0")/../.." && pwd)"
CHECK="$REPO/.github/scripts/check-architecture.sh"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

failed=0
total=0

# Fresh copy of what the check reads, in $WORK/<name>. Prints the path.
make_copy() {
  local dest="$WORK/$1" file
  mkdir -p "$dest"
  for file in settings.gradle.kts build.gradle.kts; do
    cp "$REPO/$file" "$dest/$file"
  done
  for file in $(cd "$REPO" && find app feature core -name build.gradle.kts -not -path '*/build/*'); do
    mkdir -p "$dest/$(dirname "$file")"
    cp "$REPO/$file" "$dest/$file"
  done
  local tree
  for tree in app/src feature/focus/src feature/garden/src feature/history/src core/domain/src core/data/src; do
    mkdir -p "$dest/$tree"
    (cd "$REPO/$tree" && tar cf - --exclude=build .) | (cd "$dest/$tree" && tar xf -)
  done
  printf '%s' "$dest"
}

# expect <pass|fail> <case name> <root> [fake gradlew path]
# Runs the check (static only when no fake is given) and compares the exit status.
expect() {
  local want="$1" name="$2" root="$3" fake="${4:-}" rc=0 log="$WORK/last.log"
  total=$((total + 1))
  if [ -n "$fake" ]; then
    ARCH_CHECK_ROOT="$root" GRADLEW="$fake" bash "$CHECK" >"$log" 2>&1 || rc=$?
  else
    ARCH_CHECK_ROOT="$root" bash "$CHECK" --static-only >"$log" 2>&1 || rc=$?
  fi
  if { [ "$want" = pass ] && [ "$rc" -eq 0 ]; } || { [ "$want" = fail ] && [ "$rc" -ne 0 ]; }; then
    echo "PASS: $name (expected $want, exit $rc)"
  else
    echo "FAIL: $name (expected $want, exit $rc)"
    sed 's/^/    | /' "$log"
    failed=$((failed + 1))
  fi
}

# Writes a fake gradlew to $WORK/fake-$1.sh. The body ($2) sees $module and $conf.
make_fake() {
  local path="$WORK/fake-$1.sh"
  printf '#!/usr/bin/env bash\nmodule="${2%%:dependencies}"\nconf="${4:-}"\n%s\n' "$2" >"$path"
  chmod +x "$path"
  printf '%s' "$path"
}

NORMAL='echo
echo "$conf - Compile classpath for source set (target  (androidJvm))."
echo "+--- org.jetbrains.kotlin:kotlin-stdlib:2.0.21"
echo "|    \\--- org.jetbrains:annotations:13.0"
echo "\\--- org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0"'

# Gradle cases (static rules pass in an untouched copy).
root="$(make_copy gradle-ok)"
expect pass "gradle: normal tree without forbidden libraries" "$root" "$(make_fake normal "$NORMAL")"

fake="$(make_fake room 'echo "$conf - Compile classpath."
if [ "$module" = ":feature:focus" ]; then
  echo "+--- androidx.room:room-runtime:2.7.0"
fi
echo "\\--- org.jetbrains.kotlin:kotlin-stdlib:2.0.21"')"
expect fail "gradle: androidx.room on :feature:focus classpath" "$root" "$fake"

fake="$(make_fake core-data 'echo "$conf - Compile classpath."
if [ "$module" = ":feature:focus" ]; then
  echo "+--- project :core:data"
fi
echo "\\--- org.jetbrains.kotlin:kotlin-stdlib:2.0.21"')"
expect fail "gradle: :core:data on :feature:focus classpath" "$root" "$fake"

fake="$(make_fake room-garden 'echo "$conf - Compile classpath."
if [ "$module" = ":feature:garden" ]; then
  echo "+--- androidx.room:room-runtime:2.7.0"
fi
echo "\\--- org.jetbrains.kotlin:kotlin-stdlib:2.0.21"')"
expect fail "gradle: androidx.room on :feature:garden classpath" "$root" "$fake"

fake="$(make_fake garden-data 'echo "$conf - Compile classpath."
if [ "$module" = ":feature:garden" ]; then
  echo "+--- project :core:data"
fi
echo "\\--- org.jetbrains.kotlin:kotlin-stdlib:2.0.21"')"
expect fail "gradle: :core:data on :feature:garden classpath" "$root" "$fake"

fake="$(make_fake garden-focus 'echo "$conf - Compile classpath."
if [ "$module" = ":feature:garden" ]; then
  echo "+--- project :core:domain"
  echo "+--- project :feature:focus"
fi
echo "\\--- org.jetbrains.kotlin:kotlin-stdlib:2.0.21"')"
expect fail "gradle: :feature:focus on :feature:garden classpath" "$root" "$fake"

fake="$(make_fake room-history 'echo "$conf - Compile classpath."
if [ "$module" = ":feature:history" ]; then
  echo "+--- androidx.room:room-runtime:2.7.0"
fi
echo "\\--- org.jetbrains.kotlin:kotlin-stdlib:2.0.21"')"
expect fail "gradle: androidx.room on :feature:history classpath" "$root" "$fake"

fake="$(make_fake history-data 'echo "$conf - Compile classpath."
if [ "$module" = ":feature:history" ]; then
  echo "+--- project :core:data"
fi
echo "\\--- org.jetbrains.kotlin:kotlin-stdlib:2.0.21"')"
expect fail "gradle: :core:data on :feature:history classpath" "$root" "$fake"

fake="$(make_fake history-garden 'echo "$conf - Compile classpath."
if [ "$module" = ":feature:history" ]; then
  echo "+--- project :core:domain"
  echo "+--- project :feature:garden"
fi
echo "\\--- org.jetbrains.kotlin:kotlin-stdlib:2.0.21"')"
expect fail "gradle: :feature:garden on :feature:history classpath" "$root" "$fake"

fake="$(make_fake domain-only 'echo "$conf - Compile classpath."
if [ "$module" = ":feature:garden" ] || [ "$module" = ":feature:focus" ] || [ "$module" = ":feature:history" ]; then
  echo "+--- project :core:domain"
fi
echo "\\--- org.jetbrains.kotlin:kotlin-stdlib:2.0.21"')"
expect pass "gradle: features with only :core:domain on their classpath" "$root" "$fake"

fake="$(make_fake android-domain 'echo "$conf - Compile classpath."
if [ "$module" = ":core:domain" ]; then
  echo "+--- androidx.annotation:annotation:1.8.0"
fi
echo "\\--- org.jetbrains.kotlin:kotlin-stdlib:2.0.21"')"
expect fail "gradle: androidx artifact on :core:domain classpath" "$root" "$fake"

expect fail "gradle: Gradle exits 1" "$root" "$(make_fake exit1 'echo "boom" >&2; exit 1')"
expect fail "gradle: Gradle exits 1 after printing a clean tree" "$root" "$(make_fake exit1tree "$NORMAL
exit 1")"
expect fail "gradle: no output, exit 0" "$root" "$(make_fake empty 'exit 0')"
expect fail "gradle: unrelated text, exit 0" "$root" "$(make_fake unrelated 'echo "Welcome to some other tool"; echo "nothing to see here"')"
expect fail "gradle: command not found" "$root" "$WORK/does-not-exist"

# Static cases.
expect pass "static: untouched copy" "$(make_copy static-ok)"

root="$(make_copy static-data-dep)"
printf '\ndependencies {\n    implementation(project(":core:data"))\n}\n' >>"$root/feature/focus/build.gradle.kts"
expect fail "static: :feature:focus build file depends on :core:data" "$root"

root="$(make_copy static-room-feature)"
dir="$root/feature/focus/src/main/java/org/synchz/focusgarden/feature/focus"
mkdir -p "$dir"
printf 'package org.synchz.focusgarden.feature.focus\n\nimport androidx.room.Dao\n' >"$dir/Planted.kt"
expect fail "static: import androidx.room in a :feature:focus source" "$root"

root="$(make_copy static-room-domain)"
dir="$root/core/domain/src/main/kotlin"
mkdir -p "$dir"
printf 'package planted\n\nimport androidx.room.Entity\n' >"$dir/Planted.kt"
expect fail "static: import androidx.room in a :core:domain source" "$root"

root="$(make_copy static-garden-data-dep)"
printf '\ndependencies {\n    implementation(project(":core:data"))\n}\n' >>"$root/feature/garden/build.gradle.kts"
expect fail "static: :feature:garden build file depends on :core:data" "$root"

root="$(make_copy static-garden-app-dep)"
printf '\ndependencies {\n    implementation(project(":app"))\n}\n' >>"$root/feature/garden/build.gradle.kts"
expect fail "static: :feature:garden build file depends on :app" "$root"

root="$(make_copy static-feature-to-feature)"
printf '\ndependencies {\n    implementation(project(":feature:focus"))\n}\n' >>"$root/feature/garden/build.gradle.kts"
expect fail "static: :feature:garden build file depends on :feature:focus" "$root"

root="$(make_copy static-focus-to-garden)"
printf '\ndependencies {\n    implementation(project(":feature:garden"))\n}\n' >>"$root/feature/focus/build.gradle.kts"
expect fail "static: :feature:focus build file depends on :feature:garden" "$root"

root="$(make_copy static-room-garden)"
dir="$root/feature/garden/src/main/java/org/synchz/focusgarden/feature/garden"
mkdir -p "$dir"
printf 'package org.synchz.focusgarden.feature.garden\n\nimport androidx.room.Query\n' >"$dir/Planted.kt"
expect fail "static: import androidx.room in a :feature:garden source" "$root"

root="$(make_copy static-room-garden-build)"
printf '\ndependencies {\n    implementation(libs.androidx.room.runtime)\n}\n' >>"$root/feature/garden/build.gradle.kts"
expect fail "static: Room library in the :feature:garden build file" "$root"

root="$(make_copy static-history-data-dep)"
printf '\ndependencies {\n    implementation(project(":core:data"))\n}\n' >>"$root/feature/history/build.gradle.kts"
expect fail "static: :feature:history build file depends on :core:data" "$root"

root="$(make_copy static-history-app-dep)"
printf '\ndependencies {\n    implementation(project(":app"))\n}\n' >>"$root/feature/history/build.gradle.kts"
expect fail "static: :feature:history build file depends on :app" "$root"

root="$(make_copy static-history-to-focus)"
printf '\ndependencies {\n    implementation(project(":feature:focus"))\n}\n' >>"$root/feature/history/build.gradle.kts"
expect fail "static: :feature:history build file depends on :feature:focus" "$root"

root="$(make_copy static-garden-to-history)"
printf '\ndependencies {\n    implementation(project(":feature:history"))\n}\n' >>"$root/feature/garden/build.gradle.kts"
expect fail "static: :feature:garden build file depends on :feature:history" "$root"

root="$(make_copy static-room-history)"
dir="$root/feature/history/src/main/java/org/synchz/focusgarden/feature/history"
mkdir -p "$dir"
printf 'package org.synchz.focusgarden.feature.history\n\nimport androidx.room.Query\n' >"$dir/Planted.kt"
expect fail "static: import androidx.room in a :feature:history source" "$root"

root="$(make_copy static-room-history-build)"
printf '\ndependencies {\n    implementation(libs.androidx.room.runtime)\n}\n' >>"$root/feature/history/build.gradle.kts"
expect fail "static: Room library in the :feature:history build file" "$root"

root="$(make_copy static-missing-history)"
rm "$root/feature/history/build.gradle.kts"
expect fail "static: the :feature:history build file is missing" "$root"

root="$(make_copy static-missing-garden)"
rm "$root/feature/garden/build.gradle.kts"
expect fail "static: the :feature:garden build file is missing" "$root"

root="$(make_copy static-unknown-module)"
mkdir -p "$root/feature/settings"
cp "$root/feature/garden/build.gradle.kts" "$root/feature/settings/build.gradle.kts"
printf 'include(":feature:settings")\n' >>"$root/settings.gradle.kts"
expect fail "static: a new module the check does not know" "$root"

root="$(make_copy static-unknown-include)"
printf 'include(":feature:settings")\n' >>"$root/settings.gradle.kts"
expect fail "static: settings includes a module the check does not know" "$root"

root="$(make_copy static-missing-file)"
rm "$root/core/domain/build.gradle.kts"
expect fail "static: a module build file is missing" "$root"

echo
if [ "$failed" -ne 0 ]; then
  echo "FAIL: $failed of $total case(s) did not meet their expectation."
  exit 1
fi
echo "PASS: all $total cases met their expectation."
