#!/usr/bin/env bash
set -euo pipefail
die() { echo "$*" >&2; exit 1; }
[[ $# == 2 && $1 == 1.0.0 && $2 == 1 ]] || die 'Expected versionName=1.0.0 and versionCode=1'
head=$(git rev-parse HEAD)
tagged=$(git rev-parse --verify 'refs/tags/v1.0.0^{commit}') || die 'Missing v1.0.0 tag'
[[ $head == "$tagged" ]] || die 'Local v1.0.0 does not point to HEAD'
changes=$(git status --porcelain --untracked-files=all)
[[ -z $changes ]] || die 'Dirty worktree'
git cat-file -e "$head:docs/releases/v1.0.0.md" || die 'Release notes not in tagged commit'
