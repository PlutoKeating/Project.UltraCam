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
owned_release_id=
release_url="https://github.com/$repo/releases/tag/$tag"
finish() {
    rc=$?
    trap - EXIT
    if [[ $rollback_release == 1 ]]; then
        rollback_error=$stage/rollback-get.err
        if rollback_json=$(gh api --hostname github.com "repos/$repo/releases/$owned_release_id" 2>"$rollback_error"); then
            rollback_draft=$(jq -er --argjson id "$owned_release_id" --arg tag "$tag" '
                select(.id == $id and .tag_name == $tag and (.draft | type == "boolean")) |
                if .draft then "true" else "false" end
            ' <<< "$rollback_json") || {
                printf 'ERROR: rollback state unknown for owned release ID %s (%s); manual cleanup required\n' "$owned_release_id" "$release_url" >&2
                rm -rf -- "$stage"
                exit 71
            }
            if [[ $rollback_draft == true ]]; then
                if ! gh api --hostname github.com --method DELETE "repos/$repo/releases/$owned_release_id"; then
                    printf 'ERROR: rollback DELETE failed for owned release ID %s (%s); manual cleanup required\n' "$owned_release_id" "$release_url" >&2
                    rm -rf -- "$stage"
                    exit 72
                fi
            else
                printf 'Rollback preserved public owned release ID %s (%s)\n' "$owned_release_id" "$release_url" >&2
            fi
        else
            printf 'ERROR: rollback state unknown for owned release ID %s (%s); manual cleanup required\n' "$owned_release_id" "$release_url" >&2
            rm -rf -- "$stage"
            exit 71
        fi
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

preflight_error=$stage/release-preflight.err
if gh api --hostname github.com "repos/$repo/releases/tags/$tag" >"$stage/release-preflight.json" 2>"$preflight_error"; then
    release_die "Release $tag already exists"
fi
grep -Eqi 'HTTP[^0-9]*404|HTTP 404' "$preflight_error" || release_die "Unable to confirm that release $tag does not exist"

create_payload=$stage/create-release.json
jq -n --arg tag "$tag" --arg name "UltraCam $version" --rawfile body "$stage/notes.md" '
    {tag_name: $tag, name: $name, body: $body, draft: true, prerelease: false, make_latest: "false"}
' > "$create_payload"
create_error=$stage/create-release.err
set +e
create_response=$(gh api --hostname github.com --method POST "repos/$repo/releases" --input "$create_payload" 2>"$create_error")
create_rc=$?
set -e
if [[ $create_rc != 0 ]]; then
    diagnostic_error=$stage/create-diagnostic.err
    set +e
    diagnostic_json=$(gh api --hostname github.com "repos/$repo/releases/tags/$tag" 2>"$diagnostic_error")
    diagnostic_rc=$?
    set -e
    if [[ $diagnostic_rc == 0 ]]; then
        diagnostic_fields=$(jq -er --arg tag "$tag" '
            select((.id | type == "number") and .id > 0 and .id == (.id | floor)
              and .tag_name == $tag and (.html_url | type == "string") and (.html_url | length > 0)
              and (.draft | type == "boolean")) |
            [.id, .html_url, (if .draft then "draft" else "public" end)] | @tsv
        ' <<< "$diagnostic_json") || {
            printf 'ERROR: ambiguous create outcome for %s; exact-tag diagnostic response was invalid; manual verification required\n' "$tag" >&2
            exit 73
        }
        IFS=$'\t' read -r diagnostic_id diagnostic_url diagnostic_state <<< "$diagnostic_fields"
        printf 'ERROR: ambiguous create outcome: release ID %s (%s) is %s; manual cleanup required\n' \
            "$diagnostic_id" "$diagnostic_url" "$diagnostic_state" >&2
        exit 73
    fi
    if grep -Eqi 'HTTP[^0-9]*404|HTTP 404' "$diagnostic_error"; then
        cat "$create_error" >&2
        printf 'Create request failed with exit %s; diagnostic confirmed no release found for %s\n' "$create_rc" "$tag" >&2
        exit "$create_rc"
    fi
    printf 'ERROR: ambiguous create outcome for %s; release state unknown; manual verification required\n' "$tag" >&2
    exit 73
fi
owned_release_id=$(jq -er --arg tag "$tag" '
    select((.id | type == "number") and .id > 0 and .id == (.id | floor)
      and .tag_name == $tag and .draft == true) | .id
' <<< "$create_response") || release_die "Create response did not establish an owned draft release ID; inspect $release_url"
rollback_release=1

upload_asset() {
    local path=$1
    local name=$2
    local content_type=$3
    local size encoded response
    size=$(stat -c %s "$path")
    encoded=$(jq -rn --arg value "$name" '$value | @uri')
    response=$(gh api --method POST \
        "https://uploads.github.com/repos/$repo/releases/$owned_release_id/assets?name=$encoded" \
        -H "Content-Type: $content_type" --input "$path")
    jq -e --arg name "$name" --argjson size "$size" '
        (.id | type == "number") and .id > 0 and .name == $name and .size == $size
    ' <<< "$response" >/dev/null || release_die "Upload response mismatch for $name"
}

upload_asset "$stage/$asset" "$asset" application/vnd.android.package-archive
upload_asset "$stage/$asset.sha256" "$asset.sha256" text/plain

apk_size=$(stat -c %s "$stage/$asset")
checksum_size=$(stat -c %s "$stage/$asset.sha256")
validate_release_snapshot() {
    local json=$1
    local expected_draft=$2
    jq -e --argjson id "$owned_release_id" --arg tag "$tag" --argjson draft "$expected_draft" \
        --arg apk "$asset" --arg checksum "$asset.sha256" \
        --argjson apk_size "$apk_size" --argjson checksum_size "$checksum_size" '
    .id == $id and .tag_name == $tag and .draft == $draft and
    (.assets | length == 2) and
    ((.assets | map({name, size}) | sort_by(.name)) ==
      ([{name: $apk, size: $apk_size}, {name: $checksum, size: $checksum_size}] | sort_by(.name)))
' <<< "$json" >/dev/null
}

release_json=$(gh api --hostname github.com "repos/$repo/releases/$owned_release_id")
validate_release_snapshot "$release_json" true || release_die 'Uploaded release metadata mismatch'

if [[ $mode == --publish ]]; then
    publish_payload=$stage/publish-release.json
    jq -n '{draft: false, make_latest: "true"}' > "$publish_payload"
    publish_response=$(gh api --hostname github.com --method PATCH \
        "repos/$repo/releases/$owned_release_id" --input "$publish_payload")
    validate_release_snapshot "$publish_response" false || release_die 'Publish response metadata mismatch'
    published_json=$(gh api --hostname github.com "repos/$repo/releases/$owned_release_id")
    validate_release_snapshot "$published_json" false || release_die 'Published release verification mismatch'
fi
rollback_release=0
