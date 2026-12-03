#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C
die() { echo "$*" >&2; exit 1; }
[[ $# == 1 && -f $1 ]] || die 'Expected one existing release APK'
apk=$(realpath -- "$1")
tools=${ANDROID_HOME:?Set ANDROID_HOME}/build-tools/36.0.0
badging=$("$tools/aapt" dump badging "$apk")
package=$(grep '^package:' <<< "$badging")
[[ "$package " == "package: name='com.ultracam.app' versionCode='1' versionName='1.0.0' "* ]] || die 'Unexpected APK package/version'
grep -Fxq "sdkVersion:'33'" <<< "$badging" || die 'Unexpected minSdk'
grep -Fxq "targetSdkVersion:'36'" <<< "$badging" || die 'Unexpected targetSdk'
if grep -Fxq 'application-debuggable' <<< "$badging"; then die 'Debuggable APK rejected'; fi
report=$("$tools/apksigner" verify --verbose --print-certs "$apk")
pin=7d496c931ae55c1fd5fd36898ff158607e95c4beff3e1f030d66d2e8a832d5e5
signers=$(sed -nE 's/^Signer #[0-9]+ certificate SHA-256 digest: //p' <<< "$report")
[[ $signers == "$pin" ]] || die 'Unexpected release signer certificate'
printf '%s\n' "$package" "minSdk=33 targetSdk=36" "$report"
sha256sum -- "$apk"
