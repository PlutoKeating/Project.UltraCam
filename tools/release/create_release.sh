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
rollback_release=0
finish() {
    rc=$?
    trap - EXIT
    if [[ $rollback_release == 1 ]]; then
        gh release delete "$tag" --repo "github.com/$repo" --yes >/dev/null 2>&1 || true
    fi
    rm -rf -- "$stage"
    exit "$rc"
}
trap finish EXIT
git show "$head:docs/releases/$tag.md" > "$stage/notes.md"
[[ -s $stage/notes.md ]] || release_die 'Empty release notes'
cp -- "$assets/$asset" "$assets/$asset.sha256" "$stage/"
(cd "$stage" && sha256sum "$asset" | cmp - "$asset.sha256") || release_die 'Local checksum mismatch'
"$scripts/verify_apk.sh" "$stage/$asset" "$version" "$code"
mapfile -t revisions < <(unzip -p "$stage/$asset" META-INF/version-control-info.textproto |
    sed -nE 's/^[[:space:]]*revision: "([0-9a-f]{40})"$/\1/p')
[[ ${#revisions[@]} == 1 && ${revisions[0]} == "$head" ]] || release_die 'APK was not built from tagged HEAD'

preflight_error=$stage/release-view.err
if gh release view "$tag" --repo "github.com/$repo" >/dev/null 2>"$preflight_error"; then
    release_die "Release $tag already exists"
fi
grep -Fqi 'release not found' "$preflight_error" || release_die "Unable to confirm that release $tag does not exist"

rollback_release=1
gh release create "$tag" --repo "github.com/$repo" --verify-tag --draft --latest=false \
    --title "UltraCam $version" --notes-file "$stage/notes.md"
gh release upload "$tag" "$stage/$asset" --repo "github.com/$repo"
gh release upload "$tag" "$stage/$asset.sha256" --repo "github.com/$repo"

apk_size=$(stat -c %s "$stage/$asset")
checksum_size=$(stat -c %s "$stage/$asset.sha256")
release_json=$(gh release view "$tag" --repo "github.com/$repo" --json isDraft,assets)
jq -e --arg apk "$asset" --arg checksum "$asset.sha256" \
    --argjson apk_size "$apk_size" --argjson checksum_size "$checksum_size" '
    .isDraft == true and
    (.assets | length == 2) and
    ((.assets | map({name, size}) | sort_by(.name)) ==
      ([{name: $apk, size: $apk_size}, {name: $checksum, size: $checksum_size}] | sort_by(.name)))
' <<< "$release_json" >/dev/null || release_die 'Uploaded release asset metadata mismatch'

if [[ $mode == --publish ]]; then
    gh release edit "$tag" --repo "github.com/$repo" --draft=false --latest
fi
rollback_release=0
