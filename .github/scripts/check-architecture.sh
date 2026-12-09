#!/usr/bin/env bash
# Deterministic module boundary check. Fails (exit 1) when a rule from
# docs/architecture/001-architecture-decision.md is broken, and also when it cannot prove a rule
# holds (missing file, Gradle failure, empty or unrecognized Gradle output). It fails closed.
#
# Two layers:
#   1. Static: project(...) dependencies and library aliases in each module's build file.
#   2. Resolved: the :core:domain compile classpath must hold no android, androidx or
#      com.google.dagger artifact, and the :feature:focus and :app compile classpath no androidx.room.
#      Needs Gradle; skipped with --static-only.
#
# Environment:
#   GRADLEW          Gradle command (default ./gradlew, relative to the root).
#   ARCH_CHECK_ROOT  Repository root to check (default: the repository this script is in).
set -euo pipefail

ROOT="${ARCH_CHECK_ROOT:-$(cd "$(dirname "$0")/../.." && pwd)}"
GRADLEW="${GRADLEW:-./gradlew}"

cd "$ROOT"

failures=0
fail() {
  echo "FAIL: $*" >&2
  failures=$((failures + 1))
}
# A failure that makes further checking meaningless.
fail_hard() {
  echo "FAIL: $*" >&2
  echo "Architecture check failed (cannot continue)." >&2
  exit 1
}

# Prints the non-comment lines of a file. A missing or unreadable file is a hard failure.
code_lines() {
  [ -r "$1" ] || fail_hard "cannot read $1"
  local text rc=0
  text="$(grep -vE '^[[:space:]]*(//|\*|/\*)' "$1")" || rc=$?
  [ "$rc" -le 1 ] || fail_hard "grep failed on $1"
  [ -z "$text" ] || printf '%s\n' "$text"
}

# Project dependencies declared in a build file, one module path per line (for example :core:domain).
project_deps() {
  local text rc=0
  text="$(code_lines "$1")"
  [ -n "$text" ] || return 0
  grep -oE 'project\("[^"]+"\)' <<<"$text" | sed -E 's/project\("([^"]+)"\)/\1/' | sort -u || true
}

# True when the text in $2 matches the extended regex $1.
matches() {
  grep -qE "$1" <<<"$2"
}

# Sets HITS to the matching lines (file:line:text) of pattern $1 under directory $2, and returns 0
# when there are any. A missing directory or a grep error is a hard failure.
HITS=""
tree_hits() {
  local rc=0
  [ -d "$2" ] || fail_hard "directory $2 is missing"
  HITS="$(grep -rInE "$1" --include='*.kt' --include='*.java' --include='*.kts' --include='*.xml' \
    --exclude-dir=build "$2")" || rc=$?
  [ "$rc" -le 1 ] || fail_hard "grep failed on $2"
  [ "$rc" -eq 0 ]
}

domain=core/domain/build.gradle.kts
data=core/data/build.gradle.kts
feature=feature/focus/build.gradle.kts
app=app/build.gradle.kts

for file in settings.gradle.kts build.gradle.kts "$domain" "$data" "$feature" "$app"; do
  [ -r "$file" ] || fail_hard "expected file $file is missing under $ROOT"
done

room_pattern='androidx\.room|libs\.androidx\.room|plugins\.androidx\.room'

# Rule 1: :core:domain has no project dependency and no Android, AndroidX, Hilt or Dagger library.
deps="$(project_deps "$domain")"
[ -z "$deps" ] || fail ":core:domain depends on project modules: $(tr '\n' ' ' <<<"$deps")"
domain_code="$(code_lines "$domain")"
if matches 'libs\.(androidx|hilt|dagger|android)[.A-Za-z]*|com\.android|androidx\.|com\.google\.dagger|dagger\.|plugins\.(android|hilt|ksp)' "$domain_code"; then
  fail ":core:domain build file references an Android, AndroidX, Hilt, Dagger or KSP plugin or library"
fi

# Rule 2: :core:data depends on no project other than :core:domain.
for dep in $(project_deps "$data"); do
  [ "$dep" = ":core:domain" ] || fail ":core:data depends on $dep (only :core:domain is allowed)"
done

# Rule 3: :feature:focus depends on neither :core:data nor :app.
for dep in $(project_deps "$feature"); do
  case "$dep" in
    :core:data | :app) fail ":feature:focus depends on $dep" ;;
  esac
done

# Rule 4: nothing depends on :app.
for file in "$domain" "$data" "$feature"; do
  if matches '^:app$' "$(project_deps "$file")"; then
    fail "$file depends on :app"
  fi
done

# Rule 5: Room stays inside :core:data. :feature:focus and :core:domain must not mention it in build
# files or sources, and :app must not declare a Room library or plugin in its build file.
for dir in feature/focus core/domain; do
  if tree_hits "$room_pattern" "$dir"; then
    printf '%s\n' "$HITS" >&2
    fail "$dir references androidx.room (Room lives in :core:data only)"
  fi
done
if matches "$room_pattern" "$(code_lines "$app")"; then
  fail ":app build file references Room (the repository factory in :core:data hides it)"
fi
[ -d app/src ] || fail_hard "directory app/src is missing"
app_room=""
app_rc=0
app_room="$(grep -rIE 'import androidx\.room' --include='*.kt' --exclude-dir=build app/src)" || app_rc=$?
[ "$app_rc" -le 1 ] || fail_hard "grep failed on app/src"
[ "$app_rc" -ne 0 ] || fail ":app sources import androidx.room"

# Room must stay an implementation detail of :core:data: no api(...) dependency on it.
if matches '(^|[^A-Za-z])api\(.*room' "$(code_lines "$data")"; then
  fail ":core:data exposes Room with api(...); use implementation(...)"
fi
# Room types in :core:data are internal. A public declaration in the room package fails the check.
room_dir=core/data/src/main/kotlin/org/synchz/focusgarden/core/data/room
[ -d "$room_dir" ] || fail_hard "directory $room_dir is missing"
decl_rc=0
decls="$(grep -rnE '^(public |open |abstract |data )*(class|interface|object) ' "$room_dir")" || decl_rc=$?
[ "$decl_rc" -le 1 ] || fail_hard "grep failed on $room_dir"
if [ "$decl_rc" -eq 0 ]; then
  public_decls="$(grep -vE ':[0-9]+:internal ' <<<"$decls" || true)"
  if [ -n "$public_decls" ]; then
    printf '%s\n' "$public_decls" >&2
    fail "a Room declaration in :core:data is not internal"
  fi
fi

# Every module build file must be covered by a rule above.
for file in $(find . -name build.gradle.kts -not -path './build/*' -not -path '*/build/*' | sed 's|^\./||' | sort); do
  case "$file" in
    build.gradle.kts | "$app" | "$domain" | "$data" | "$feature") ;;
    *) fail "unchecked module build file: $file (add it to check-architecture.sh)" ;;
  esac
done

# Runs Gradle for the dependencies of $1 in configuration $2 and sets CLASSPATH to its output.
# Fails hard when Gradle fails, prints nothing, or prints something that is not a dependency report.
CLASSPATH_OUT=""
resolve_classpath() {
  local module="$1" conf="$2" out
  if ! out="$("$GRADLEW" --quiet "$module:dependencies" --configuration "$conf" 2>&1)"; then
    printf '%s\n' "$out" >&2
    fail_hard "could not resolve $module $conf (Gradle failed)"
  fi
  [ -n "$out" ] || fail_hard "could not resolve $module $conf (Gradle printed nothing)"
  if ! matches "^[|+\\\\ -]*(\\+---|\\\\---)|No dependencies|(^|[[:space:]])$conf( |\$)" "$out"; then
    printf '%s\n' "$out" >&2
    fail_hard "could not resolve $module $conf (unrecognized Gradle output)"
  fi
  CLASSPATH_OUT="$out"
}

# Resolved classpath checks. Need Gradle.
if [ "${1:-}" != "--static-only" ]; then
  for module in :feature:focus :app; do
    resolve_classpath "$module" debugCompileClasspath
    if matches 'androidx\.room' "$CLASSPATH_OUT"; then
      fail "$module compile classpath contains androidx.room"
    fi
    if [ "$module" = ":feature:focus" ] && matches '^[|+\\ -]*project :core:data' "$CLASSPATH_OUT"; then
      fail ":feature:focus compile classpath contains :core:data"
    fi
  done
  resolve_classpath :core:domain compileClasspath
  echo "$CLASSPATH_OUT"
  if matches '(^|[^A-Za-z0-9_.-])(com\.android[.A-Za-z]*|android|androidx[.A-Za-z]*|com\.google\.dagger)[:.]' "$CLASSPATH_OUT"; then
    fail ":core:domain compile classpath contains a prohibited group (android, androidx, com.google.dagger)"
  fi
  if matches '^[|+\\ -]*project :' "$CLASSPATH_OUT"; then
    fail ":core:domain compile classpath contains a project module"
  fi
fi

if [ "$failures" -ne 0 ]; then
  echo "Architecture check failed with $failures violation(s)." >&2
  exit 1
fi
echo "Architecture check passed."
