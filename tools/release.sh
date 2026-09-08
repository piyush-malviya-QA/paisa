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

# Reads one signing detail from local.properties, then from the environment.
have_detail() {
    local property="$1" variable="$2" value=""
    if [ -f local.properties ]; then
        value="$(sed -n "s/^${property}=//p" local.properties | head -1)"
    fi
    [ -n "$value" ] || value="${!variable:-}"
    [ -n "$value" ]
}

note_missing() { missing="${missing}  $1"$'\n'; }

missing=""
have_detail paisa.storeFile     PAISA_STORE_FILE     || note_missing "paisa.storeFile     / PAISA_STORE_FILE"
have_detail paisa.storePassword PAISA_STORE_PASSWORD || note_missing "paisa.storePassword / PAISA_STORE_PASSWORD"
have_detail paisa.keyAlias      PAISA_KEY_ALIAS      || note_missing "paisa.keyAlias      / PAISA_KEY_ALIAS"
have_detail paisa.keyPassword   PAISA_KEY_PASSWORD   || note_missing "paisa.keyPassword   / PAISA_KEY_PASSWORD"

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

apksigner="$(command -v apksigner || true)"
if [ -z "$apksigner" ] && [ -n "${ANDROID_HOME:-}" ]; then
    apksigner="$(find "$ANDROID_HOME/build-tools" -name apksigner -type f 2>/dev/null | sort -V | tail -1)"
fi

if [ -z "$apksigner" ]; then
    printf '\nrelease: apksigner was not found, so the signature was not checked.\n' >&2
    printf 'release: it lives in $ANDROID_HOME/build-tools/<version>/apksigner.\n' >&2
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
