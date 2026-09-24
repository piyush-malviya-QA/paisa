#!/usr/bin/env bash
#
# Builds the release Paisa app: the bundle Play wants, and the APK for a direct
# install. Runs the tests first and checks the signature afterwards.
#
# It refuses to produce an unsigned build, and it refuses a build signed with the
# Android debug key. Every Android install shares that key, so a release carrying
# it is worse than no release.
#
# Usage:  tools/release.sh [--major]
#
#   --major bumps MAJOR.0 instead of the usual MINOR +1 - see tools/bump_version.sh.

set -euo pipefail
cd "$(dirname "$0")/.."

say() { printf '\n== %s\n' "$*"; }
fail() { printf '\nrelease: %s\n' "$*" >&2; exit 1; }

case "${1:-}" in
    --major|"") ;;
    *) fail "unknown argument '$1'. Usage: tools/release.sh [--major]" ;;
esac

# ---------------------------------------------------------------- signing keys

# Reads one value out of local.properties.
from_properties() {
    [ -f local.properties ] || return 0
    sed -n "s/^$1=//p" local.properties | head -1
}

# True when a signing detail is set, in local.properties or in the environment.
# The environment value is passed in rather than looked up by name, because
# macOS still ships bash 3.2 and indirect expansion is not worth the risk.
have_detail() {
    local value
    value="$(from_properties "$1")"
    [ -n "$value" ] || value="$2"
    [ -n "$value" ]
}

note_missing() { missing="${missing}  $1"$'\n'; }

missing=""
have_detail paisa.storeFile     "${PAISA_STORE_FILE:-}"     || note_missing "paisa.storeFile     / PAISA_STORE_FILE"
have_detail paisa.storePassword "${PAISA_STORE_PASSWORD:-}" || note_missing "paisa.storePassword / PAISA_STORE_PASSWORD"
have_detail paisa.keyAlias      "${PAISA_KEY_ALIAS:-}"      || note_missing "paisa.keyAlias      / PAISA_KEY_ALIAS"
have_detail paisa.keyPassword   "${PAISA_KEY_PASSWORD:-}"   || note_missing "paisa.keyPassword   / PAISA_KEY_PASSWORD"

if [ -n "$missing" ]; then
    printf 'release: the signing details are not set.\n\nMissing:\n' >&2
    printf '%s' "$missing" >&2
    cat >&2 <<'GUIDE'

Make an upload key once, and keep it outside this repository:

  keytool -genkeypair -v -keystore ~/paisa-upload.jks -alias paisa \
          -keyalg RSA -keysize 2048 -validity 10000

Then put the details in local.properties, which git ignores:

  paisa.storeFile=/absolute/path/to/paisa-upload.jks
  paisa.storePassword=...
  paisa.keyAlias=paisa
  paisa.keyPassword=...

Losing this key means never updating the app on Play again. Back it up.
GUIDE
    exit 1
fi

# ----------------------------------------------------------------- the toolkit

# Android Studio installs the SDK but does not export ANDROID_HOME, so look in
# the places it actually lives before giving up.
if [ -z "${ANDROID_HOME:-}" ]; then
    for candidate in \
        "${ANDROID_SDK_ROOT:-}" \
        "$(from_properties sdk.dir)" \
        "$HOME/Library/Android/sdk" \
        "$HOME/Android/Sdk"
    do
        if [ -n "$candidate" ] && [ -d "$candidate/platforms" ]; then
            ANDROID_HOME="$candidate"
            break
        fi
    done
fi

if [ -z "${ANDROID_HOME:-}" ]; then
    fail "no Android SDK found. Set ANDROID_HOME, or add sdk.dir to local.properties.
       Android Studio keeps it at ~/Library/Android/sdk on a Mac."
fi
export ANDROID_HOME
printf 'Android SDK: %s\n' "$ANDROID_HOME"

# The Android Gradle Plugin needs JDK 17 or newer. A Mac often still answers
# with an older Java, and the failure that follows says nothing useful.
java_major="$(java -version 2>&1 | sed -n 's/.*version "\([0-9][0-9]*\).*/\1/p' | head -1)"
if [ -z "$java_major" ] || [ "$java_major" -lt 17 ]; then
    fail "this build needs JDK 17 or newer, and java reported '${java_major:-none}'.
       Android Studio ships one. Point at it with:
       export JAVA_HOME=\"/Applications/Android Studio.app/Contents/jbr/Contents/Home\""
fi

# ----------------------------------------------------------------- versioning

GRADLE_FILE="app/build.gradle.kts"

# A locally built, never-committed version once shadowed what git thought was
# the latest (see tools/bump_version.sh) - refusing to run against an already
# dirty build.gradle.kts means this script's own auto-commit below never mixes
# with, or silently discards, some other uncommitted edit sitting there.
if ! git diff --quiet -- "$GRADLE_FILE" || ! git diff --cached --quiet -- "$GRADLE_FILE"; then
    fail "$GRADLE_FILE has uncommitted changes already. Commit or stash them first -
       this script bumps and commits the version itself, and won't risk mixing
       that with whatever's already sitting there uncommitted."
fi

say "Bumping the version"
tools/bump_version.sh "$@"

# Read back what was just written, for the output filenames and the commit
# message below - the same values, so they can never disagree with each other.
new_code="$(grep -oE 'versionCode = [0-9]+' "$GRADLE_FILE" | grep -oE '[0-9]+')"
new_name="$(grep -oE 'versionName = "[^"]+"' "$GRADLE_FILE" | grep -oE '"[^"]+"' | tr -d '"')"

app_name="$(sed -n 's/.*name="app_name">\(.*\)<\/string>.*/\1/p' app/src/main/res/values/strings.xml | head -1)"
[ -n "$app_name" ] || fail "could not find app_name in app/src/main/res/values/strings.xml"

# Only tools/bump_version.sh's edit has touched $GRADLE_FILE at this point (the
# guard above proved that), so it's always safe to discard on a failed build -
# nothing else's work is in there to lose.
committed=false
cleanup() {
    if [ "$committed" = false ]; then
        git checkout -- "$GRADLE_FILE"
        printf '\nrelease: reverted the version bump since the build did not finish.\n' >&2
    fi
}
trap cleanup EXIT

# ------------------------------------------------------------------- the build

say "Running the tests"
./gradlew --console=plain :app:testDebugUnitTest

say "Building the release bundle and APK"
./gradlew --console=plain :app:bundleRelease :app:assembleRelease

bundle="app/build/outputs/bundle/release/app-release.aab"
apk="app/build/outputs/apk/release/app-release.apk"
[ -f "$bundle" ] || fail "the bundle was not produced at $bundle"
[ -f "$apk" ] || fail "the APK was not produced at $apk"

# Gradle's own output names never carry the version - rename the copies handed
# out below so two builds sitting in a Downloads folder never get confused for
# each other.
dist_bundle="$(dirname "$bundle")/${app_name}-${new_name}.aab"
dist_apk="$(dirname "$apk")/${app_name}-${new_name}.apk"
cp "$bundle" "$dist_bundle"
cp "$apk" "$dist_apk"
bundle="$dist_bundle"
apk="$dist_apk"

# ------------------------------------------------------------- the signature

# The glob is already sorted, so the last match is the newest build-tools. This
# avoids sort -V, which the sort on a Mac does not have.
apksigner="$(command -v apksigner || true)"
if [ -z "$apksigner" ]; then
    for candidate in "$ANDROID_HOME"/build-tools/*/apksigner; do
        if [ -x "$candidate" ]; then apksigner="$candidate"; fi
    done
fi

if [ -z "$apksigner" ]; then
    printf '\nrelease: apksigner was not found, so the signature was not checked.\n' >&2
    printf 'release: install the build-tools in Android Studio, under SDK Manager.\n' >&2
else
    say "Checking the signature"
    certs="$("$apksigner" verify --print-certs "$apk")"
    printf '%s\n' "$certs"
    case "$certs" in
        *"CN=Android Debug"*)
            fail "this APK is signed with the Android debug key. Fix the signing details." ;;
    esac
fi

# --------------------------------------------------------------- commit the bump

git add "$GRADLE_FILE"
git commit -m "Bump version to ${new_name} (${new_code})" --quiet
committed=true
say "Committed version bump: ${new_name} (${new_code})"

# ------------------------------------------------------- the download page

# No auto-generated notes here on purpose - the last few one-line version-bump
# commits carry no real changelog. Run tools/publish_download.sh again by hand
# with a real notes string once release notes are written, if wanted.
tools/publish_download.sh "$apk" "$new_code" "$new_name"

say "Done"
printf '  bundle, upload this one to Play:  %s\n' "$bundle"
printf '  APK, for installing directly:     %s\n' "$apk"
printf '\nTurn on Play App Signing at the first upload, so the key above stays\n'
printf 'only an upload key and can be rotated if it ever leaks.\n'
printf '\nThe version bump is committed locally - push it (git push) along with\n'
printf 'whatever GitHub Release you cut from this build.\n'
