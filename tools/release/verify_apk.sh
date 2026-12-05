#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C
scripts=$(cd "$(dirname "$0")" && pwd)
# shellcheck source=release_lib.sh
source "$scripts/release_lib.sh"
[[ $# == 3 && -f $1 ]] || release_die 'Usage: verify_apk.sh <apk> <expected-version> <expected-version-code>'
validate_release_identity "$2" "$3"
apk=$(realpath -- "$1")
version=$2
code=$3
tools=${ANDROID_HOME:?Set ANDROID_HOME}/build-tools/36.0.0
badging=$("$tools/aapt" dump badging "$apk")
package=$(grep '^package:' <<< "$badging")
[[ $package == "package: name='com.ultracam.app' "* ]] || release_die 'Unexpected APK package'
[[ " $package " == *" versionName='$version' "* ]] || release_die 'Unexpected APK versionName'
[[ " $package " == *" versionCode='$code' "* ]] || release_die 'Unexpected APK versionCode'
grep -Fxq "sdkVersion:'33'" <<< "$badging" || release_die 'Unexpected minSdk'
grep -Fxq "targetSdkVersion:'36'" <<< "$badging" || release_die 'Unexpected targetSdk'
if grep -Fxq 'application-debuggable' <<< "$badging"; then release_die 'Debuggable APK rejected'; fi
if ! report=$("$tools/apksigner" verify --verbose --print-certs "$apk"); then
    release_die 'APK signature verification failed'
fi
pin=7d496c931ae55c1fd5fd36898ff158607e95c4beff3e1f030d66d2e8a832d5e5
mapfile -t signers < <(sed -nE 's/^Signer #[0-9]+ certificate SHA-256 digest: //p' <<< "$report" | tr '[:upper:]' '[:lower:]')
[[ ${#signers[@]} == 1 && ${signers[0]} == "$pin" ]] || release_die 'Unexpected release signer certificate'
printf '%s\n' "$package" "minSdk=33 targetSdk=36" "signerSha256=$pin"
sha256sum -- "$apk"
