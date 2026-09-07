# Paisa

A personal finance tracker for Android. It reads bank SMS and works out where your
money is. You never type a transaction.

Everything stays on the phone. The app has no internet permission.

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

## Building

```bash
./gradlew :app:testDebugUnitTest     # run the tests
./gradlew :app:assembleRelease       # build the APK
```

Needs JDK 17 and the Android SDK, compile SDK 35, min SDK 26.

## Testing note

`app/src/test/resources/corpus.tsv` is a real SMS inbox export. It is **not** in git,
because it is personal data. Without it the full corpus test skips. Every other test
runs.

## Play Store

Google allows `READ_SMS` for budget apps under the "SMS-based money management"
exception, with a declaration form. `SEND_SMS` is **not** covered, so a published
build must drop it and use the missed call only.

This build is meant to be installed directly as an APK.
