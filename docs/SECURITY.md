# Security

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
own hand-off to the share sheet, which it announces first, so sharing the
diagnostics file does not cost the user a second unlock. That rule is in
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

## Checking it on a device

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
- Share the diagnostics file. Coming back from the share sheet must not ask
  for the PIN again. Pressing Home and reopening must. Read the file — there
  should be no real digit in it.

