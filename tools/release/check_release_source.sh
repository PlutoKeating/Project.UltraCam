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
