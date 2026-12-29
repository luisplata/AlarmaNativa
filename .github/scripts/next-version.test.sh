#!/usr/bin/env bash
# Self-tests for next-version.sh. Run: bash .github/scripts/next-version.test.sh
# Exits non-zero when any assertion fails.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SCRIPT="$SCRIPT_DIR/next-version.sh"
WORK="$(mktemp -d)"
cleanup() { rm -rf "$WORK"; }
trap cleanup EXIT

PASSED=0
FAILED=0

pass() { PASSED=$((PASSED + 1)); }

fail_case() {
  printf 'FAIL: %s\n' "$*" >&2
  FAILED=$((FAILED + 1))
}

assert_eq() {
  local label="$1" expected="$2" actual="$3"
  if [ "$expected" = "$actual" ]; then
    pass
  else
    fail_case "$label: expected [$expected], got [$actual]"
  fi
}

assert_contains() {
  local label="$1" needle="$2" haystack="$3"
  case "$haystack" in
    *"$needle"*) pass ;;
    *) fail_case "$label: expected to contain [$needle], got [$haystack]" ;;
  esac
}

OUT=""
ERR=""
STATUS=0

# run_next_version <args...>: runs the script and captures stdout, stderr and status.
run_next_version() {
  STATUS=0
  OUT="$(bash "$SCRIPT" "$@" 2>"$WORK/stderr")" || STATUS=$?
  ERR="$(cat "$WORK/stderr")"
}

expect_version() {
  local label="$1" name="$2" code="$3" tag="$4"
  assert_eq "$label exit status" "0" "$STATUS"
  assert_eq "$label outputs" "version_name=${name}
version_code=${code}
tag=${tag}" "$OUT"
}

expect_error() {
  local label="$1" needle="${2:-}"
  assert_eq "$label exit status" "1" "$STATUS"
  assert_eq "$label stdout empty" "" "$OUT"
  case "$ERR" in
    "next-version: error: "*) pass ;;
    *) fail_case "$label: stderr must start with 'next-version: error: ', got [$ERR]" ;;
  esac
  if [ -n "$needle" ]; then
    assert_contains "$label stderr" "$needle" "$ERR"
  fi
}

TAGS_FILE="$WORK/tags.txt"

# check_compute <label> <bump> <tags (space separated)> <name> <code> <tag>
check_compute() {
  local label="$1" bump="$2" tags="$3" name="$4" code="$5" tag="$6"
  # Space-separated tags, written one per line.
  # shellcheck disable=SC2086
  printf '%s\n' $tags > "$TAGS_FILE"
  run_next_version compute "$bump" --tags-file "$TAGS_FILE"
  expect_version "$label" "$name" "$code" "$tag"
}

# check_compute_error <label> <bump> <tags (space separated)> <stderr needle>
check_compute_error() {
  local label="$1" bump="$2" tags="$3" needle="$4"
  # shellcheck disable=SC2086
  printf '%s\n' $tags > "$TAGS_FILE"
  run_next_version compute "$bump" --tags-file "$TAGS_FILE"
  expect_error "$label" "$needle"
}

# --- compute: bump from the highest tag -------------------------------------

# patch/minor/major from v1.0.0
check_compute "patch from v1.0.0" patch "v1.0.0" 1.0.1 1000001 v1.0.1
check_compute "minor from v1.0.0" minor "v1.0.0" 1.1.0 1001000 v1.1.0
check_compute "major from v1.0.0" major "v1.0.0" 2.0.0 2000000 v2.0.0

# legacy two-part tag v1.0 normalizes to 1.0.0
check_compute "legacy v1.0 patch" patch "v1.0" 1.0.1 1000001 v1.0.1
check_compute "legacy v1.0 minor" minor "v1.0" 1.1.0 1001000 v1.1.0
check_compute "legacy v1.0 major" major "v1.0" 2.0.0 2000000 v2.0.0

# legacy v1.0 and full v1.0.0 together (same versionCode) -> base 1.0.0
check_compute "legacy + full duplicate" patch "v1.0 v1.0.0" 1.0.1 1000001 v1.0.1

# numeric order, not lexicographic: v1.10.0 > v1.2.3
check_compute "numeric order v1.10.0 > v1.2.3" patch "v1.2.3 v1.10.0" 1.10.1 1010001 v1.10.1

# invalid tags ignored: base is v1.0.1
check_compute "invalid tags ignored" patch "v1.0 foo v1.0.0-beta v1.0.1 v1.2.3.4 v1000.0.0" 1.0.2 1000002 v1.0.2

# no valid tags fails with empty stdout
check_compute_error "no valid tags" patch "foo v1.0.0-beta v1.2.3.4 v1000.0.0" "no valid semver tag"

# bump outside patch|minor|major fails
check_compute_error "invalid bump" minorx "v1.0.0" "invalid bump"

# overflow fails naming the component
check_compute_error "minor overflow" minor "v1.999.0" "minor"
check_compute_error "patch overflow" patch "v1.0.999" "patch"
check_compute_error "major overflow" major "v999.0.0" "major"

# --- from-tag ---------------------------------------------------------------

# strict vX.Y.Z
run_next_version from-tag v1.2.0
expect_version "from-tag v1.2.0" 1.2.0 1002000 v1.2.0

# two-part, pre-release and out-of-range tags fail
run_next_version from-tag v1.2
expect_error "from-tag two-part" "vX.Y.Z"
run_next_version from-tag v1.2.0-beta
expect_error "from-tag pre-release" "vX.Y.Z"
run_next_version from-tag v1000.0.0
expect_error "from-tag out of range" "0..999"

# --- check-tag and git tag source -------------------------------------------

# check-tag: absent passes, local tag fails, tag on a temp bare remote fails
REPO="$WORK/repo"
REMOTE="$WORK/remote.git"
git -c init.defaultBranch=main init -q --bare "$REMOTE"
git -c init.defaultBranch=main init -q "$REPO"
git -C "$REPO" config user.email "test@example.com"
git -C "$REPO" config user.name "Test"
git -C "$REPO" config commit.gpgsign false
git -C "$REPO" config core.autocrlf false
git -C "$REPO" remote add origin "$REMOTE"
(
  cd "$REPO"
  printf 'test\n' > file.txt
  git add file.txt
  git commit -q -m "init"
)

cd "$REPO"
run_next_version check-tag v1.0.1
assert_eq "check-tag absent exit status" "0" "$STATUS"
assert_eq "check-tag absent stdout empty" "" "$OUT"

git -C "$REPO" tag v1.0.1
run_next_version check-tag v1.0.1
expect_error "check-tag local tag exists" "locally"

git -C "$REPO" push -q origin v1.0.1
git -C "$REPO" tag -d v1.0.1 > /dev/null
run_next_version check-tag v1.0.1
expect_error "check-tag remote tag exists" "origin"

# compute without --tags-file reads `git tag -l`
git -C "$REPO" tag v1.2.0
git -C "$REPO" tag v1.10.0
run_next_version compute patch
expect_version "compute from git tag -l" 1.10.1 1010001 v1.10.1

if [ "$FAILED" -eq 0 ]; then
  printf 'next-version.test.sh: all %d assertions passed\n' "$PASSED"
else
  printf 'next-version.test.sh: %d passed, %d failed\n' "$PASSED" "$FAILED" >&2
  exit 1
fi
