#!/usr/bin/env bash
#
# Uploads the just-built release APK and a matching latest.json to the public
# Vercel Blob store backing geassforge.com/paisa/download. UpdateChecker.kt
# fetches latest.json from there; the app never carries any upload
# credential, only tools/release.sh (locally) and Bitrise (in CI) do.
#
# Optional by design: with no PAISA_BLOB_TOKEN set, this is a no-op, so a
# plain local release build still works with nothing configured. tools/
# release.sh calls this automatically as its last step.
#
# Usage: tools/publish_download.sh <apk-path> <versionCode> <versionName> [notes]

set -euo pipefail
cd "$(dirname "$0")/.."

fail() { printf '\npublish_download: %s\n' "$*" >&2; exit 1; }

if [ -z "${PAISA_BLOB_TOKEN:-}" ]; then
    printf '\npublish_download: PAISA_BLOB_TOKEN not set, skipping the download-page upload.\n' >&2
    exit 0
fi

apk_path="${1:-}"
version_code="${2:-}"
version_name="${3:-}"
notes="${4:-}"

[ -n "$apk_path" ]      || fail "usage: tools/publish_download.sh <apk-path> <versionCode> <versionName> [notes]"
[ -n "$version_code" ]  || fail "missing versionCode"
[ -n "$version_name" ]  || fail "missing versionName"
[ -f "$apk_path" ]      || fail "no such file: $apk_path"

# Vercel Blob's upload endpoint is one fixed host regardless of which store
# the token belongs to - the token itself picks the store. The response's
# "url" is the object's real public URL, on that store's own subdomain,
# which is how the store's public base URL gets discovered the first time
# this runs (print it below; put it in UpdateChecker.kt and the download
# page once known).
BLOB_API="https://blob.vercel-storage.com"
apk_name="$(basename "$apk_path")"

upload() {
    local pathname="$1" file="$2" content_type="$3"
    curl -sS -X PUT "${BLOB_API}/paisa/${pathname}" \
        -H "Authorization: Bearer ${PAISA_BLOB_TOKEN}" \
        -H "x-api-version: 7" \
        -H "x-content-type: ${content_type}" \
        -H "x-add-random-suffix: 0" \
        --data-binary "@${file}"
}

printf '\n== Publishing %s to the download page\n' "$apk_name"

apk_response="$(upload "$apk_name" "$apk_path" "application/vnd.android.package-archive")"
apk_url="$(printf '%s' "$apk_response" | grep -oE '"url":"[^"]+"' | head -1 | cut -d'"' -f4)"
[ -n "$apk_url" ] || fail "APK upload did not return a url. Response: $apk_response"
printf 'APK:  %s\n' "$apk_url"

escaped_notes="$(printf '%s' "$notes" | sed 's/\\/\\\\/g; s/"/\\"/g' | tr '\n' ' ')"
latest_json="$(printf '{"versionCode":%s,"versionName":"%s","url":"https://geassforge.com/paisa/download","notes":"%s"}' \
    "$version_code" "$version_name" "$escaped_notes")"
latest_json_file="$(mktemp)"
printf '%s' "$latest_json" > "$latest_json_file"

json_response="$(upload "latest.json" "$latest_json_file" "application/json")"
rm -f "$latest_json_file"
json_url="$(printf '%s' "$json_response" | grep -oE '"url":"[^"]+"' | head -1 | cut -d'"' -f4)"
[ -n "$json_url" ] || fail "latest.json upload did not return a url. Response: $json_response"
printf 'latest.json: %s\n' "$json_url"

printf '\nIf UpdateChecker.kt or the download page still points at a placeholder URL,\n'
printf 'update them to match the host above (it stays the same on every future run).\n'
