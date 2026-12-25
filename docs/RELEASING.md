# Release guide

## Release signing

The release build is minified by R8 and signed with a real key. There is no
fallback to the debug key: without the details below, `assembleRelease` produces
an **unsigned** APK on purpose.

Make an upload key once:

```bash
keytool -genkeypair -v -keystore paisa-upload.jks -alias paisa \
        -keyalg RSA -keysize 2048 -validity 10000
```

Keep that file and its passwords outside this repository. Then put the details in
`local.properties`, which git ignores:

```properties
paisa.storeFile=/absolute/path/to/paisa-upload.jks
paisa.storePassword=...
paisa.keyAlias=paisa
paisa.keyPassword=...
```

A build machine can use the environment instead: `PAISA_STORE_FILE`,
`PAISA_STORE_PASSWORD`, `PAISA_KEY_ALIAS`, `PAISA_KEY_PASSWORD`.

Then build:

```bash
tools/release.sh
```

That runs the tests, builds both outputs, and checks the signature. It finds the
Android SDK on its own, including where Android Studio puts it on a Mac. It
stops early if the JDK is older than 17, if the signing details are missing, or
if the result carries the Android debug key.

| Output | Path | Use |
| --- | --- | --- |
| Bundle | `app/build/outputs/bundle/release/Paisa-<versionName>.aab` | Upload this to Play |
| APK | `app/build/outputs/apk/release/Paisa-<versionName>.apk` | Install directly on a phone |

Play takes the **`.aab`**, not the APK. `./gradlew :app:bundleRelease` builds it
on its own if you would rather not use the script.

Turn on **Play App Signing** at the first upload. Google then holds the signing
key, and this upload key can be rotated if it ever leaks. Losing the upload key
means never updating the app on Play again, so back it up.

## Publishing a direct-APK release (no Play Store)

Paisa is also distributed as a signed APK, checked by `UpdateChecker.kt` on
every app open. That used to mean a GitHub Release on this repo — but the repo
is **private**, so the anonymous URL the checker fetched 404'd for anyone
without repo access (confirmed by testing a real release). Distribution now
goes through a public Vercel Blob store instead, fed by a small download page
on the Paisa marketing site (`geassforge.com/paisa/download`, in the separate
`linkverse-website` repo) — nothing about this needs the `paisa` repo itself
to be public.

`tools/release.sh` builds and signs `Paisa-<versionName>.apk`/`.aab`
(`app/build/outputs/.../`), then calls `tools/publish_download.sh`, which
uploads the APK and a matching `latest.json` to the Blob store — but only if
`PAISA_BLOB_TOKEN` is set in the environment. Without it, `publish_download.sh`
is a no-op and the release build still succeeds locally with nothing
published. To wire it up:

1. Get the Blob store's read-write token from the Vercel dashboard (Storage →
   `linkverse-website-blob` → Settings) and export it:
   ```bash
   export PAISA_BLOB_TOKEN=...
   ```
2. Run `tools/release.sh` as usual (see "Release signing" above) — it bumps
   the version, builds, signs, and publishes in one go.
3. `publish_download.sh` prints the object URLs it uploaded to. The very
   first time this runs, put that host into `LATEST_JSON_URL` in
   `UpdateChecker.kt` (currently a placeholder) and into the fetch URL on
   `linkverse-website`'s `/paisa/download` page — it's the same host on every
   run after that, so this is a one-time step.

CI (Bitrise, not GitHub Actions — see below) runs the same two scripts on a
release build, with `PAISA_BLOB_TOKEN` and the signing details as Bitrise
secrets, so a release can also be cut without a local machine.

**Why not GitHub Actions:** tried twice (hosted runner, then self-hosted) and
abandoned both times — this account's billing lock blocks Actions from
dispatching *any* workflow run, not just hosted runners. Bitrise is a
separate, unaffected account.

