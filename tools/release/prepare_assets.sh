#!/usr/bin/env bash
set -euo pipefail
scripts=$(cd "$(dirname "$0")" && pwd)
source "$scripts/release_lib.sh"
[[ $# == 4 && -f $1 && ! -e $2 ]] || release_die 'Usage: prepare_assets.sh <apk> <new-output-directory> <version> <version-code>'
validate_release_identity "$3" "$4"
out=$2
mkdir -p -- "$(dirname "$out")"
stage=$(mktemp -d -- "$(dirname "$out")/.release.XXXXXXXX")
trap 'rm -rf -- "$stage"' EXIT
asset=UltraCam-$3.apk
cp -- "$1" "$stage/$asset"
"$scripts/verify_apk.sh" "$stage/$asset" "$3" "$4"
(cd "$stage" && sha256sum "$asset" > "$asset.sha256")
mv -T -- "$stage" "$out"
