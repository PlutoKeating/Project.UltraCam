#!/usr/bin/env bash
set -euo pipefail
[[ $# == 2 && ! -e $2 ]] || { echo 'Usage: prepare_assets.sh <apk> <new-output-directory>' >&2; exit 1; }
scripts=$(cd "$(dirname "$0")" && pwd)
out=$2
mkdir -p -- "$(dirname "$out")"
stage=$(mktemp -d -- "$(dirname "$out")/.release.XXXXXXXX")
trap 'rm -rf -- "$stage"' EXIT
asset=UltraCam-1.0.0.apk
cp -- "$1" "$stage/$asset"
"$scripts/verify_apk.sh" "$stage/$asset"
(cd "$stage" && sha256sum "$asset" > "$asset.sha256")
mv -T -- "$stage" "$out"
