#!/usr/bin/env bash
set -euo pipefail
die() { echo "$*" >&2; exit 1; }
[[ $# == 3 && $1 == --local-verified && $2 =~ ^[1-9][0-9]*$ ]] || die 'Usage: create_draft_release.sh --local-verified <validation-run-id> <asset-directory>'
run=$2
assets=$(realpath -- "$3")
repo=PlutoKeating/Project.UltraCam
tag=v1.0.0
asset=UltraCam-1.0.0.apk
cd "$(git rev-parse --show-toplevel)"
tools/release/check_release_source.sh 1.0.0 1
head=$(git rev-parse HEAD)
tag_object=$(git rev-parse "refs/tags/$tag")
[[ $(gh api --hostname github.com "repos/$repo/git/ref/tags/$tag" --jq .object.sha) == "$tag_object" ]] || die 'Remote tag differs from local tag'
run_api="repos/$repo/actions/runs/$run"
attempt=$(gh api --hostname github.com "$run_api" | jq -er --arg sha "$head" --arg tag "$tag" --arg repo "$repo" '
  select(.status == "completed" and .conclusion == "success" and .event == "push"
    and .path == ".github/workflows/android.yml" and .head_repository.full_name == $repo
    and (.head_branch == $tag or .head_branch == "main") and .head_sha == $sha) | .run_attempt') || die 'Expected successful Android CI push for tagged HEAD'
[[ $attempt =~ ^[1-9][0-9]*$ ]] || die 'Invalid CI attempt'
gh api --hostname github.com "$run_api/attempts/$attempt/jobs" | jq -e '
  [.jobs[] | select(.name == "validation")] | length == 1 and .[0].status == "completed" and .[0].conclusion == "success"' >/dev/null || die 'Validation job did not pass'

stage=$(mktemp -d)
trap 'rm -rf -- "$stage"' EXIT
git show "$head:docs/releases/$tag.md" > "$stage/notes.md"
[[ -s $stage/notes.md ]] || die 'Empty release notes'
cp -- "$assets/$asset" "$assets/$asset.sha256" "$stage/"
(cd "$stage" && sha256sum "$asset" | cmp - "$asset.sha256") || die 'Local checksum mismatch'
tools/release/verify_apk.sh "$stage/$asset"
# AGP includes this Git revision inside the signed Release APK.
revision=$(unzip -p "$stage/$asset" META-INF/version-control-info.textproto | sed -nE 's/^[[:space:]]*revision: "([0-9a-f]{40})"$/\1/p')
[[ $revision == "$head" ]] || die 'APK was not built from tagged HEAD'
gh release create "$tag" --repo "github.com/$repo" --verify-tag --draft --latest=false --title 'UltraCam 1.0.0' \
    --notes-file "$stage/notes.md" "$stage/$asset" "$stage/$asset.sha256"
