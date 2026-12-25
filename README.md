# Paisa

Paisa is an Android app that tracks your money from bank SMS. It reads the messages, finds your accounts and cards and logs each payment. You never type a transaction

Your bank messages and balances never leave the phone. The database is encrypted and the app opens only with a fingerprint or PIN

## Features

1. Reads your inbox once to find your bank accounts and cards
2. Logs every new bank SMS as a transaction
3. Tracks bank balances and credit card dues
4. Shows unclear messages on a Review screen so you can fix them
5. Sorts spending into categories that you choose
6. Searches your full history by payee, amount, date, account and category
7. Shows budgets, subscriptions and monthly spending
8. Shows your total bank balance in a home screen widget
9. Converts foreign card payments to rupees

Paisa reads messages from HDFC, Kotak, ICICI, SBI, UCO and Axis

## When it uses the internet

| Use | What it sends | Can you turn it off |
| --- | --- | --- |
| Check for a new app version | Nothing about you or your money | Yes, in Setup |
| Get the exchange rate for a foreign card payment | Currency code and date only | No |

> The version check does not work yet. `LATEST_JSON_URL` in `UpdateChecker.kt` still has a placeholder. The [release guide](docs/RELEASING.md) shows how to set it

## How the balance is worked out

Every account has an **anchor**. This is a known balance with a date and time

```
balance = anchor + every transaction after the anchor
```

The anchor comes from a bank SMS that shows a balance or from a balance you type in. For a credit card it is `credit limit - available limit`

If a bank SMS shows a different balance from the app, Paisa shows the gap as unrecorded activity. It never hides it

## Tech stack

| Part | Tool |
| --- | --- |
| App | Kotlin and Jetpack Compose |
| Database | Room with SQLCipher |
| Widgets | Glance and RemoteViews |
| SMS rules | Python script that writes the Kotlin parser |
| Tests | JUnit and Robolectric |

## Build and test

You need JDK 17 and the Android SDK with compile SDK 35. The app runs on Android 8.0 or newer

```bash
git clone https://github.com/piyush-malviya-QA/paisa.git
cd paisa
./gradlew :app:testDebugUnitTest     # run the tests
./gradlew :app:assembleDebug         # build a test APK
```

The full parser test needs `app/src/test/resources/corpus.tsv`. That file is a real SMS export so it is not in git. Without it that one test is skipped and all other tests run

## Release signing

1. Add your keystore details to `local.properties`. Git ignores this file
2. Run `tools/release.sh`

The script raises the version, runs the tests, builds the APK and AAB and checks the signature. The [release guide](docs/RELEASING.md) has every step

## Folders

App code is in `app/src/main/java/dev/piyush/paisa/`

| Path | What is inside |
| --- | --- |
| `parse/` | SMS parser. Made by `tools/codegen.py` so don't edit it by hand |
| `data/` | Database, balances, categories and search |
| `security/` | App lock, PIN and encryption keys |
| `ui/` | Screens |
| `widget/` | Home screen widgets |
| `net/` and `update/` | The only 2 places that use the internet |
| `tools/` | Parser rules and release scripts |

## More docs

1. [Parser](docs/PARSER.md) explains how SMS rules work and how to change them
2. [Security](docs/SECURITY.md) explains encryption, app lock and what to check on a phone
3. [Release guide](docs/RELEASING.md) covers signing and publishing
4. [Play Store](docs/PLAY_STORE.md) has the answers for the permission and data safety forms
5. [Change log](CHANGES.md) lists what changed in each version

## License

This is a private project. No license is given to copy or reuse the code
