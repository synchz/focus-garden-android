#!/usr/bin/env bash
# Deterministic module boundary check. Fails (exit 1) when a rule from
# docs/architecture/001-architecture-decision.md is broken.
#
# Two layers:
#   1. Static: project(...) dependencies and library aliases in each module's build file.
#   2. Resolved: the :core:domain compile classpath must hold no android, androidx or
#      com.google.dagger artifact. Needs Gradle; skipped with --static-only.
set -euo pipefail

cd "$(dirname "$0")/../.."

failures=0
fail() {
  echo "FAIL: $*" >&2
  failures=$((failures + 1))
}

# Project dependencies declared in a build file, one module path per line (for example :core:domain).
project_deps() {
  grep -oE 'project\("[^"]+"\)' "$1" | sed -E 's/project\("([^"]+)"\)/\1/' | sort -u || true
}

# Lines that are not comments.
code_lines() {
  grep -vE '^[[:space:]]*(//|\*|/\*)' "$1" || true
}

domain=core/domain/build.gradle.kts
data=core/data/build.gradle.kts
feature=feature/focus/build.gradle.kts
app=app/build.gradle.kts

# Rule 1: :core:domain has no project dependency and no Android, AndroidX, Hilt or Dagger library.
deps="$(project_deps "$domain")"
[ -z "$deps" ] || fail ":core:domain depends on project modules: $(echo "$deps" | tr '\n' ' ')"
if code_lines "$domain" | grep -qE 'libs\.(androidx|hilt|dagger|android)[.A-Za-z]*|com\.android|androidx\.|com\.google\.dagger|dagger\.|plugins\.(android|hilt|ksp)'; then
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
  if project_deps "$file" | grep -qx ':app'; then
    fail "$file depends on :app"
  fi
done

# Every module build file must be covered by a rule above.
for file in $(find . -name build.gradle.kts -not -path './build/*' -not -path '*/build/*' | sed 's|^\./||' | sort); do
  case "$file" in
    build.gradle.kts | "$app" | "$domain" | "$data" | "$feature") ;;
    *) fail "unchecked module build file: $file (add it to check-architecture.sh)" ;;
  esac
done

# Resolved classpath check for :core:domain.
if [ "${1:-}" != "--static-only" ]; then
  classpath="$(./gradlew --quiet :core:domain:dependencies --configuration compileClasspath)"
  echo "$classpath"
  if echo "$classpath" | grep -E '(^|[^A-Za-z0-9_.-])(com\.android[.A-Za-z]*|android|androidx[.A-Za-z]*|com\.google\.dagger)[:.]' >/dev/null; then
    echo "$classpath" | grep -E '(^|[^A-Za-z0-9_.-])(com\.android[.A-Za-z]*|android|androidx[.A-Za-z]*|com\.google\.dagger)[:.]' >&2 || true
    fail ":core:domain compile classpath contains a prohibited group (android, androidx, com.google.dagger)"
  fi
  if echo "$classpath" | grep -qE '^[|+\\ -]*project :'; then
    fail ":core:domain compile classpath contains a project module"
  fi
fi

if [ "$failures" -ne 0 ]; then
  echo "Architecture check failed with $failures violation(s)." >&2
  exit 1
fi
echo "Architecture check passed."
