#!/usr/bin/env bash
set -euo pipefail
scripts=$(cd "$(dirname "$0")" && pwd)
# shellcheck source=release_lib.sh
source "$scripts/release_lib.sh"
[[ $# == 2 ]] || release_die 'Usage: check_release_source.sh <version> <version-code>'
validate_release_identity "$1" "$2"
version=$1
tag=v$version
head=$(git rev-parse HEAD)
tagged=$(git rev-parse --verify "refs/tags/$tag^{commit}") || release_die "Missing $tag tag"
[[ $head == "$tagged" ]] || release_die "Local $tag does not point to HEAD"
changes=$(git status --porcelain --untracked-files=all)
[[ -z $changes ]] || release_die 'Dirty worktree'
git cat-file -e "$tagged:docs/releases/$tag.md" || release_die 'Release notes not in tagged commit'
build_gradle=$(git show "$tagged:app/build.gradle.kts")
mapfile -t source_versions < <(sed -nE 's/^[[:space:]]*versionName[[:space:]]*=[[:space:]]*"([^"]+)"[[:space:]]*$/\1/p' <<< "$build_gradle")
mapfile -t source_codes < <(sed -nE 's/^[[:space:]]*versionCode[[:space:]]*=[[:space:]]*([0-9]+)[[:space:]]*$/\1/p' <<< "$build_gradle")
[[ ${#source_versions[@]} == 1 ]] || release_die 'Expected exactly one source versionName'
[[ ${#source_codes[@]} == 1 ]] || release_die 'Expected exactly one source versionCode'
validate_release_identity "${source_versions[0]}" "${source_codes[0]}"
[[ $version == "${source_versions[0]}" ]] || release_die "CLI version does not match source versionName ${source_versions[0]}"
[[ $2 == "${source_codes[0]}" ]] || release_die "CLI version code does not match source versionCode ${source_codes[0]}"
