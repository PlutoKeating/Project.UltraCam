#!/usr/bin/env bash

release_die() {
    echo "$*" >&2
    exit 1
}

validate_release_identity() {
    [[ $# == 2 ]] || release_die 'Expected release version and version code'
    local version=$1
    local code=$2
    local number='(0|[1-9][0-9]*)'
    local prerelease='(0|[1-9][0-9]*|[0-9A-Za-z-]*[A-Za-z-][0-9A-Za-z-]*)'
    local semver="^${number}\\.${number}\\.${number}(-${prerelease}(\\.${prerelease})*)?(\\+[0-9A-Za-z-]+(\\.[0-9A-Za-z-]+)*)?$"
    [[ $version =~ $semver ]] || release_die "Invalid semantic version: $version"
    [[ $code =~ ^[1-9][0-9]*$ ]] || release_die "Invalid positive version code: $code"
}
