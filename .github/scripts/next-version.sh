#!/usr/bin/env bash
# next-version.sh — computes release versions from semver git tags (bash + git).
#
#   next-version.sh compute <patch|minor|major> [--tags-file <file>]
#   next-version.sh from-tag <vX.Y.Z>
#   next-version.sh check-tag <tag>
#
# Tags: vX.Y.Z (each component 0..999) and the legacy two-part vX.Y, normalized
# to X.Y.0; any other tag is ignored. Base = highest valid tag by versionCode,
# compared numerically. versionCode = major * 1000000 + minor * 1000 + patch.
# Success: exit 0, stdout has exactly the lines version_name=, version_code=,
# tag=. Failure: exit 1, empty stdout, "next-version: error: <detail>" on stderr.
set -euo pipefail

PROG="next-version"

fail() {
  printf '%s: error: %s\n' "$PROG" "$*" >&2
  exit 1
}

usage() {
  fail "$1"$'\n'"usage: next-version.sh compute <patch|minor|major> [--tags-file <file>] | from-tag <vX.Y.Z> | check-tag <tag>"
}

# strip_leading_zeros <digits>: "007" -> "7", "000" -> "0".
strip_leading_zeros() {
  local value="$1"
  while [ "${#value}" -gt 1 ] && [ "${value#0}" != "$value" ]; do value="${value#0}"; done
  printf '%s\n' "$value"
}

# parse_components <major> <minor> <patch>: sets V_MAJOR, V_MINOR and V_PATCH.
# Returns 1 and sets V_BAD_COMPONENT when a component is > 999.
parse_components() {
  local major minor patch
  major="$(strip_leading_zeros "$1")"
  minor="$(strip_leading_zeros "$2")"
  patch="$(strip_leading_zeros "$3")"
  V_BAD_COMPONENT=""
  # Leading zeros are gone, so more than 3 digits means > 999.
  if [ "${#major}" -gt 3 ]; then V_BAD_COMPONENT="major"; return 1; fi
  if [ "${#minor}" -gt 3 ]; then V_BAD_COMPONENT="minor"; return 1; fi
  if [ "${#patch}" -gt 3 ]; then V_BAD_COMPONENT="patch"; return 1; fi
  V_MAJOR=$((10#$major)); V_MINOR=$((10#$minor)); V_PATCH=$((10#$patch))
}

# emit_version <major> <minor> <patch>: prints the three key=value outputs.
emit_version() {
  local major="$1" minor="$2" patch="$3"
  local name="${major}.${minor}.${patch}"
  local code=$((major * 1000000 + minor * 1000 + patch))
  printf 'version_name=%s\nversion_code=%s\ntag=v%s\n' "$name" "$code" "$name"
}

cmd_compute() {
  local bump="" tags_file=""
  if [ "$#" -lt 1 ]; then fail "compute: missing bump (expected patch, minor or major)"; fi
  bump="$1"
  shift
  while [ "$#" -gt 0 ]; do
    case "$1" in
      --tags-file)
        [ "$#" -ge 2 ] || fail "compute: --tags-file requires a file path"
        tags_file="$2"
        shift 2
        ;;
      *) fail "compute: unknown argument '$1'" ;;
    esac
  done
  case "$bump" in
    patch|minor|major) ;;
    *) fail "invalid bump '$bump' (expected patch, minor or major)" ;;
  esac

  local best_code="" best_tag="" best_major=0 best_minor=0 best_patch=0

  # consider_tag <tag>: remembers the tag with the highest versionCode.
  consider_tag() {
    local tag="$1" line_major line_minor line_patch
    if [[ "$tag" =~ ^v([0-9]+)\.([0-9]+)\.([0-9]+)$ ]]; then
      line_major="${BASH_REMATCH[1]}"; line_minor="${BASH_REMATCH[2]}"; line_patch="${BASH_REMATCH[3]}"
    elif [[ "$tag" =~ ^v([0-9]+)\.([0-9]+)$ ]]; then
      # Legacy two-part tag (e.g. v1.0) is normalized to X.Y.0.
      line_major="${BASH_REMATCH[1]}"; line_minor="${BASH_REMATCH[2]}"; line_patch="0"
    else
      return 0
    fi
    if ! parse_components "$line_major" "$line_minor" "$line_patch"; then return 0; fi
    local code=$((V_MAJOR * 1000000 + V_MINOR * 1000 + V_PATCH))
    if [ -z "$best_code" ] || [ "$code" -gt "$best_code" ]; then
      best_code="$code"; best_tag="$tag"
      best_major="$V_MAJOR"; best_minor="$V_MINOR"; best_patch="$V_PATCH"
    fi
  }

  local line git_tags
  if [ -n "$tags_file" ]; then
    [ -r "$tags_file" ] || fail "tags file not found or not readable: $tags_file"
    while IFS= read -r line || [ -n "$line" ]; do consider_tag "${line%$'\r'}"; done < "$tags_file"
  else
    git_tags="$(git tag -l 2>/dev/null)" || fail "cannot list git tags (run inside a git repository or pass --tags-file)"
    while IFS= read -r line || [ -n "$line" ]; do consider_tag "${line%$'\r'}"; done <<< "$git_tags"
  fi
  if [ -z "$best_code" ]; then
    fail "no valid semver tag found (expected tags like v1.0.0; legacy v1.0 is accepted)"
  fi

  local new_major="$best_major" new_minor="$best_minor" new_patch="$best_patch"
  case "$bump" in
    patch) new_patch=$((best_patch + 1)) ;;
    minor) new_minor=$((best_minor + 1)); new_patch=0 ;;
    major) new_major=$((best_major + 1)); new_minor=0; new_patch=0 ;;
  esac
  if [ "$new_major" -gt 999 ]; then fail "bump '$bump' from $best_tag overflows major (would be $new_major, max 999)"; fi
  if [ "$new_minor" -gt 999 ]; then fail "bump '$bump' from $best_tag overflows minor (would be $new_minor, max 999)"; fi
  if [ "$new_patch" -gt 999 ]; then fail "bump '$bump' from $best_tag overflows patch (would be $new_patch, max 999)"; fi
  emit_version "$new_major" "$new_minor" "$new_patch"
}

cmd_from_tag() {
  [ "$#" -eq 1 ] || fail "from-tag: expected exactly one tag argument (vX.Y.Z)"
  local tag="$1"
  if [[ ! "$tag" =~ ^v([0-9]+)\.([0-9]+)\.([0-9]+)$ ]]; then
    fail "invalid tag '$tag' (expected vX.Y.Z, e.g. v1.2.0)"
  fi
  if ! parse_components "${BASH_REMATCH[1]}" "${BASH_REMATCH[2]}" "${BASH_REMATCH[3]}"; then
    fail "invalid tag '$tag': $V_BAD_COMPONENT component is outside 0..999"
  fi
  emit_version "$V_MAJOR" "$V_MINOR" "$V_PATCH"
}

cmd_check_tag() {
  [ "$#" -eq 1 ] || fail "check-tag: expected exactly one tag argument"
  local tag="$1" remote
  [ -n "$tag" ] || fail "check-tag: tag must not be empty"
  case "$tag" in *[!A-Za-z0-9._-]*) fail "check-tag: invalid tag name '$tag'" ;; esac
  if git rev-parse -q --verify "refs/tags/$tag" >/dev/null 2>&1; then
    fail "tag $tag already exists locally"
  fi
  remote="$(git ls-remote --tags origin "refs/tags/$tag" 2>/dev/null)" \
    || fail "cannot check remote tags for $tag (is 'origin' configured and reachable?)"
  if [ -n "$remote" ]; then fail "tag $tag already exists on origin"; fi
  return 0
}

main() {
  if [ "$#" -lt 1 ]; then usage "missing subcommand"; fi
  local subcommand="$1"
  shift
  case "$subcommand" in
    compute) cmd_compute "$@" ;;
    from-tag) cmd_from_tag "$@" ;;
    check-tag) cmd_check_tag "$@" ;;
    *) usage "unknown subcommand '$subcommand'" ;;
  esac
}

main "$@"
