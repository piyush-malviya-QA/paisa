#!/usr/bin/env bash
#
# Builds the release Paisa app: the bundle Play wants, and the APK for a direct
# install. Runs the tests first and checks the signature afterwards.
#
# It refuses to produce an unsigned build, and it refuses a build signed with the
# Android debug key. Every Android install shares that key, so a release carrying
# it is worse than no release.
#
# Usage:  tools/release.sh

set -euo pipefail
cd "$(dirname "$0")/.."

say() { printf '\n== %s\n' "$*"; }
fail() { printf '\nrelease: %s\n' "$*" >&2; exit 1; }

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

# ------------------------------------------------------------------- the build

say "Running the tests"
./gradlew --console=plain :app:testDebugUnitTest

say "Building the release bundle and APK"
./gradlew --console=plain :app:bundleRelease :app:assembleRelease

bundle="app/build/outputs/bundle/release/app-release.aab"
apk="app/build/outputs/apk/release/app-release.apk"
[ -f "$bundle" ] || fail "the bundle was not produced at $bundle"
[ -f "$apk" ] || fail "the APK was not produced at $apk"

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

say "Done"
printf '  bundle, upload this one to Play:  %s\n' "$bundle"
printf '  APK, for installing directly:     %s\n' "$apk"
printf '\nTurn on Play App Signing at the first upload, so the key above stays\n'
printf 'only an upload key and can be rotated if it ever leaks.\n'
