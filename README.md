# Paisa

A personal finance tracker for Android. It reads bank SMS and works out where your
money is. You never type a transaction.

Everything stays on the phone. The app has no internet permission, the database is
encrypted, and a fingerprint or a PIN stands in front of it.

## What it does

- Reads your inbox **once** to find your bank accounts and cards.
- Logs every **new** bank SMS as a transaction from that moment on.
- Tracks bank balances and credit card outstanding.
- Asks your bank for the current balance by missed call or SMS.
- Shows anything it was unsure about in a Review screen.
- Puts your total across all bank accounts on the home screen, as a widget.
- Lets you add, delete and retype an account or card by hand in Setup.

## How the money math works

Every account keeps an **anchor**: one known good balance with a timestamp.

```
balance = anchor + every transaction after the anchor
```

An anchor comes from a bank SMS that states a balance, from a balance enquiry reply,
or from you typing one. A credit card anchor is `credit limit - available limit`.

When a stated balance disagrees with the running total, the gap is shown as
unrecorded activity. It is never hidden.

## The parser

Rules live in `tools/rules.py`. That file is the **single source of truth**.
`tools/codegen.py` generates `app/src/main/java/dev/piyush/paisa/parse/Parser.kt`
from it, so Python and Kotlin can never disagree.

```bash
cd tools && python3 codegen.py && cp Parser.kt ../app/src/main/java/dev/piyush/paisa/parse/Parser.kt
```

Banks covered: HDFC, Kotak, ICICI, SBI, UCO, Axis.

When no rule matches a message from a known bank, a generic extractor takes over. It
finds the amount by its currency word, the account by its masked number, and the
direction by the verb. That keeps the app working when a bank changes its wording.

## Security

The app holds bank messages, card numbers and balances. It is built so that
holding the phone is not the same as reading them.

**The database is encrypted.** `paisa.db` is a SQLCipher database. The passphrase
is 32 random bytes made on this phone. It is kept wrapped by an AES key that
lives inside the Android Keystore and never leaves it, so a copy of the app's
data pulled off the device cannot be opened anywhere else. The wrapping is in
`security/SecureStore.kt`, the passphrase in `security/DbKey.kt`.

An older install with a plaintext `paisa.db` is converted on first start by
`data/DbCrypto.kt`, through SQLCipher's own export, so no data is lost.

**The app locks itself.** A fingerprint, or a PIN when there is no strong sensor,
is needed on every start and every time the app leaves the screen. The PIN is
stored only as a slow salted hash, and wrong tries earn a doubling wait, so a
four digit PIN cannot be worked through by hand. See `security/PinHash.kt` and
`security/AttemptLimiter.kt`.

Leaving the screen normally locks the app at once. The one exception is the app's
own hand-off to the dialer or the share sheet, which it announces first, so a
missed call balance does not cost the user a second unlock. That rule is in
`security/LockPolicy.kt`.

**The screen is not recordable.** `FLAG_SECURE` blocks screenshots, screen
recording and the thumbnail the task switcher shows.

**Diagnostics leave redacted.** The shared message log replaces every digit with
a 9 and renames the accounts, so it still shows why a message did not parse
without showing the amounts or the card numbers. See `data/Redact.kt`. The
FileProvider hands out only that one folder.

**Nothing is backed up.** `allowBackup="false"` plus `data_rules.xml` keep the app
out of cloud backup and device transfer.

**The Keystore key does not ask for a fingerprint.** It cannot: the SMS receiver
has to store a transaction while the app is locked, and a key that needed the
user present would drop those messages.

### Checking it on a device

The PIN hash, the lockout, the lock policy and the redaction are covered by unit
tests. The rest needs a real phone:

```bash
# The database must not start with "SQLite format 3".
adb shell run-as dev.piyush.paisa cat databases/paisa.db | head -c 16 | xxd
```

- Install over an older build and confirm the accounts and history survive.
- Start the app cold: the lock must appear before any figure does.
- Unlock by fingerprint, then again with "Use PIN".
- Get the PIN wrong six times and confirm the wait appears.
- Try a screenshot inside the app. It must fail.
- Ask a bank for a balance by missed call. Coming back from the dialer must not
  ask for the PIN again. Pressing Home and reopening must.
- Share the diagnostics file and read it. There should be no real digit in it.

## Building

```bash
./gradlew :app:testDebugUnitTest     # run the tests
./gradlew :app:assembleRelease       # build the APK
```

Needs JDK 17 and the Android SDK, compile SDK 35, min SDK 26.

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
| Bundle | `app/build/outputs/bundle/release/app-release.aab` | Upload this to Play |
| APK | `app/build/outputs/apk/release/app-release.apk` | Install directly on a phone |

Play takes the **`.aab`**, not the APK. `./gradlew :app:bundleRelease` builds it
on its own if you would rather not use the script.

Turn on **Play App Signing** at the first upload. Google then holds the signing
key, and this upload key can be rotated if it ever leaks. Losing the upload key
means never updating the app on Play again, so back it up.

## Testing note

`app/src/test/resources/corpus.tsv` is a real SMS inbox export. It is **not** in git,
because it is personal data. Without it the full corpus test skips. Every other test
runs.

## Play Store

**Permissions.** Google allows `READ_SMS` and `RECEIVE_SMS` for budget apps under
the "SMS-based money management" exception, declared on the Permissions
Declaration form. `SEND_SMS` is **not** covered by that exception. This build
keeps `SEND_SMS` for the balance enquiry by text, so the declaration has to
describe that use and review may still refuse it. Nothing else depends on it:
the missed call path works on its own, so `SEND_SMS` can be dropped later without
any redesign.

**Data safety form.** Answer it like this:

| Question | Answer |
| --- | --- |
| Data collected | Financial info (transactions, balances) and Messages (SMS) |
| Shared with third parties | No |
| Transmitted off the device | No. The app has no `INTERNET` permission. |
| Encrypted in transit | Not applicable, nothing is sent |
| Encrypted at rest | Yes, SQLCipher with a Keystore held key |
| Can the user request deletion | Yes, from Setup: clear activity, clear log, delete an account |

The Security section above is the evidence behind those answers.

This build can also be installed directly as an APK.
