#!/usr/bin/env bash
set -euo pipefail
scripts=$(cd "$(dirname "$0")" && pwd)
# shellcheck source=release_lib.sh
source "$scripts/release_lib.sh"
usage='Usage: create_release.sh --local-verified <validation-run-id> <asset-directory> <version> <version-code> (--draft|--publish)'
[[ $# == 6 && $1 == --local-verified && $2 =~ ^[1-9][0-9]*$ && ($6 == --draft || $6 == --publish) ]] || release_die "$usage"
run=$2
assets=$(realpath -- "$3")
version=$4
code=$5
mode=$6
validate_release_identity "$version" "$code"
repo=PlutoKeating/Project.UltraCam
tag=v$version
asset=UltraCam-$version.apk

cd "$(git rev-parse --show-toplevel)"
"$scripts/check_release_source.sh" "$version" "$code"
head=$(git rev-parse HEAD)
tag_object=$(git rev-parse "refs/tags/$tag")
remote_tag=$(gh api --hostname github.com "repos/$repo/git/ref/tags/$tag" --jq .object.sha)
[[ $remote_tag == "$tag_object" ]] || release_die 'Remote tag differs from local tag'

run_api="repos/$repo/actions/runs/$run"
attempt=$(gh api --hostname github.com "$run_api" | jq -er --arg sha "$head" --arg tag "$tag" --arg repo "$repo" '
  select(.status == "completed" and .conclusion == "success" and .event == "push"
    and .path == ".github/workflows/android.yml" and .head_repository.full_name == $repo
    and (.head_branch == $tag or .head_branch == "main") and .head_sha == $sha) | .run_attempt') || release_die 'Expected successful Android CI push for tagged HEAD'
[[ $attempt =~ ^[1-9][0-9]*$ ]] || release_die 'Invalid CI attempt'
gh api --hostname github.com "$run_api/attempts/$attempt/jobs" | jq -e '
  [.jobs[] | select(.name == "validation")] | length == 1 and .[0].status == "completed" and .[0].conclusion == "success"' >/dev/null || release_die 'Validation job did not pass'

stage=$(mktemp -d)
trap 'rm -rf -- "$stage"' EXIT
git show "$head:docs/releases/$tag.md" > "$stage/notes.md"
[[ -s $stage/notes.md ]] || release_die 'Empty release notes'
cp -- "$assets/$asset" "$assets/$asset.sha256" "$stage/"
(cd "$stage" && sha256sum "$asset" | cmp - "$asset.sha256") || release_die 'Local checksum mismatch'
"$scripts/verify_apk.sh" "$stage/$asset" "$version" "$code"
mapfile -t revisions < <(unzip -p "$stage/$asset" META-INF/version-control-info.textproto |
    sed -nE 's/^[[:space:]]*revision: "([0-9a-f]{40})"$/\1/p')
[[ ${#revisions[@]} == 1 && ${revisions[0]} == "$head" ]] || release_die 'APK was not built from tagged HEAD'

release_args=(release create "$tag" --repo "github.com/$repo" --verify-tag)
if [[ $mode == --draft ]]; then
    release_args+=(--draft --latest=false)
else
    release_args+=(--latest=true)
fi
release_args+=(--title "UltraCam $version" --notes-file "$stage/notes.md" "$stage/$asset" "$stage/$asset.sha256")
gh "${release_args[@]}"
