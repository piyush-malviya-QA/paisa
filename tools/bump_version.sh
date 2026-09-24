#!/usr/bin/env bash
#
# Bumps versionCode (+1) and versionName (MAJOR.MINOR, minor +1) in
# app/build.gradle.kts. Does not touch git - tools/release.sh calls this and
# owns committing the result, only once a release build actually succeeds.
#
# This exists because a locally built, never-committed version (2.8) once
# shadowed what git thought was the latest (2.6): the next real release
# reused an old, lower versionCode and Android refused to install it over
# the untracked one already on the phone. Bumping automatically, on every
# release build, means the committed version can never again fall behind
# what actually got built and installed.
#
# Usage: tools/bump_version.sh

set -euo pipefail
cd "$(dirname "$0")/.."

GRADLE_FILE="app/build.gradle.kts"

fail() { printf '\nbump_version: %s\n' "$*" >&2; exit 1; }

current_code="$(grep -oE 'versionCode = [0-9]+' "$GRADLE_FILE" | grep -oE '[0-9]+' || true)"
current_name="$(grep -oE 'versionName = "[^"]+"' "$GRADLE_FILE" | grep -oE '"[^"]+"' | tr -d '"' || true)"

[ -n "$current_code" ] || fail "could not find versionCode in $GRADLE_FILE"
[ -n "$current_name" ] || fail "could not find versionName in $GRADLE_FILE"

new_code=$((current_code + 1))

major="${current_name%%.*}"
minor="${current_name#*.}"
case "$minor" in
    ''|*[!0-9]*) fail "versionName '$current_name' isn't MAJOR.MINOR - not sure how to bump it. Edit $GRADLE_FILE by hand instead." ;;
esac
new_name="${major}.$((minor + 1))"

sed -i '' "s/versionCode = ${current_code}/versionCode = ${new_code}/" "$GRADLE_FILE"
sed -i '' "s/versionName = \"${current_name}\"/versionName = \"${new_name}\"/" "$GRADLE_FILE"

printf 'versionCode %s -> %s, versionName %s -> %s\n' \
    "$current_code" "$new_code" "$current_name" "$new_name"
