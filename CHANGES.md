# Paisa - change log

## 2026-09-07 - version 1.0, first build

### What was built
A native Android app that reads bank SMS and tracks money. Kotlin, Jetpack Compose,
Room database. No internet permission. All data stays on the phone.

### Files created

| File | What it does | Why |
|---|---|---|
| `parse/Parser.kt` | 37 parsing rules across HDFC, Kotak, ICICI, UCO, SBI | Turns raw SMS into transactions |
| `data/Db.kt` | Room entities: accounts, txns, anchors, learned | Local storage |
| `data/Balance.kt` | Anchor plus rollforward balance engine | Handles SMS with and without a balance |
| `data/Repo.kt` | Inbox scan, account discovery, ingest | Reads SMS, finds accounts on its own |
| `ui/Vm.kt` | ViewModel, totals, actions | Screen state |
| `ui/Screens.kt` | Home, Accounts, Activity, Review, Setup | The five screens |
| `MainActivity.kt` | Permission gate, bottom navigation | App entry |
| `SmsReceiver.kt` | Catches each new SMS live | Keeps data current without a scan |
| `test/ParserTest.kt` | 6 tests, includes a full corpus run | Proves the parser on real data |
| `test/BalanceTest.kt` | 7 tests | Proves the balance math |

### Design decisions and why

**1. Rules were written against real data, not guessed.**
The 2,598 message export was decoded and clustered first. Every rule matches a real
message shape from that inbox.

**2. Balance uses anchor plus rollforward.**
Balance = last known good balance + every transaction after it.
An anchor comes from a bank SMS that states a balance, or from the user typing one.
HDFC UPI and Kotak UPI messages carry no balance, so this was required.

**3. Drift is reported, not hidden.**
When a stated balance disagrees with the running total, the gap is shown.
On the real data this found 21 gaps on the main HDFC account. Those are cash
withdrawals, charges, or SMS that never arrived.

**4. Credit cards use the same engine.**
Card outstanding = credit limit - available limit. Banks state the available limit
in card SMS. So one engine serves both accounts and cards.

**5. Debit cards fold into their bank account.**
`SMS BLOCK DC` versus `SMS BLOCK CC` in HDFC messages tells a debit card from a
credit card. Money on a debit card leaves the bank account, so it is logged there.

**6. Low confidence goes to review, never to the bin.**
Foreign currency spends and unmatched bank messages land in the Review screen.
A user fix is saved as a local learned rule.

### Test result on the real 2,596 message corpus
```
bank messages kept   1825
parsed               1782   (97.6%)
sent to review         43   (2.4%)

DEBIT 1528 | CREDIT 88 | CARD_SPEND 61 | CARD_PAYMENT 50
CARD_STATEMENT 44 | BALANCE 9 | CARD_REFUND 2
```
13 of 13 unit tests pass.

### Accounts found automatically
HDFC 1111 (bank), HDFC 9999 (debit card of 1111), Kotak 2222 (bank),
UCO 3333 (bank), SBI 4444 (bank), HDFC 5555 (credit card),
HDFC 6666 (credit card), ICICI 7777 (credit card), ICICI FASTag (wallet).

### Known limits
- Kotak sends no balance in any SMS. That account will ask you for a balance once.
- Credit card outstanding needs the credit limit typed in Setup.
- The app cannot go on the Play Store, because Google restricts `READ_SMS`.
  Install the APK directly.

---

## 2026-09-07 - version 1.1, bug fix build

You reported: wrong bank accounts, extra accounts, Kotak messages not parsing,
and transactions not tracking. I found four real defects in the corpus. All are fixed.

### Defect 1 - wrong account numbers (this caused the extra accounts)
The old regex captured the **first** four digits after the mask, not the last four.

| SMS text | Build 1 read | Correct |
|---|---|---|
| `A/c XX161111` | account **1695** | account **1111** |
| `AC XXXXX424444` | account 4444 (lucky) | account 4444 |

So a ghost account `HDFC 1695` appeared, and its transactions were taken away from
your real HDFC account.

**Fix:** the pattern now captures the whole digit run and the engine always takes the
last four digits. Test: `sixDigitMaskTakesTheLastFourDigits`.

### Defect 2 - accounts with no number at all
Three messages, such as the ICICI cashback SMS, name no card. The old code still
tried to make an account from them.

**Fix:** no account number means no account. Those messages go to Review.
Test: `messageWithNoAccountNumberMakesNoAccount`.

### Defect 3 - duplicate accounts after you changed a type in Setup
The account id was `HDFC:5555:CARD`. The type was inside the id. When you changed
the type in Setup, the next SMS made a **second** account with the new type.

**Fix:** the id is now `HDFC:5555`. Type is a normal editable field.
Test: `idHasNoTypeInIt`, `sameCardAlwaysGivesTheSameId`.

### Defect 4 - group numbering broke some rules silently
Rules mixed numbered and named regex groups. Adding a merchant group shifted the
account group by one, so `Alert! Paid Rs. 2807.00 ... A/c XX1111` returned no account.

**Fix:** every rule now uses named groups only. Group order can never break a rule again.
Test: `namedGroupsFixTheMissingAccount`.

### Kotak
On your February export, 332 of 388 Kotak messages already parsed. The other 56 were
all real noise: OTPs, autopay notices, surveys. Two things were still wrong:

1. Your **Kotak debit card XX8888** was never recognised. `You've spent Rs.2.00 thru
   Kotak Bank Debit Card XX8888` now has its own rule, and it folds into Kotak 2222.
2. Defect 1 above was scattering Kotak transactions.

Your inbox now holds seven months I have never seen. If Kotak changed its wording
since February, the new generic extractor below should still catch it.

### New: generic extractor, so a wording change cannot break the app
When no template matches a message from a known bank, the app now falls back to a
general reader: it finds the amount by its currency word, the account by its masked
number, the direction by the verb, and the balance by the `Avl Bal` phrase.

On your corpus this found formats the templates never had, including the Kotak debit
card and three ICICI reversals. A generic result with an account is accepted. Without
an account it goes to Review. Test: `genericFallbackCatchesAnUnseenFormat`.

### New: debit cards merge on their own
A debit card has its own number, so it looked like an extra account. The app now links
it to the bank account behind it automatically, and Setup shows `counted inside HDFC 1111`.
You can change the link.

### New in Setup
- **Start fresh** - clears every transaction and re-reads the inbox. Names and limits stay.
- **Hide this account** - for any account that is not yours.

### New: Python and Kotlin can no longer disagree
The rules now live in one file, `tools/rules.py`. `tools/codegen.py` generates
`Parser.kt` from it. A rule fixed in one place is fixed in both.

### Result
```
                build 1        build 2
kept              1825           1820
parsed            1782  97.6%    1791  98.4%
review              43            29
ghost accounts       3             0
unit tests          13            22   all pass
```

### Accounts now found (correct)
HDFC 1111 bank, HDFC 9999 debit card -> merges into 1111,
Kotak 2222 bank, Kotak 8888 debit card -> merges into 2222,
UCO 3333 bank, SBI 4444 bank,
HDFC 5555 card, HDFC 6666 card, ICICI 7777 card, ICICI FASTag.

---

## 2026-09-07 - version 2.0, new-messages-only plus balance enquiry

You asked for three changes. All are done.

### 1. Old SMS are no longer parsed for transactions

`scanInbox()` is replaced by `discoverAccounts()`. It reads the inbox once, but only
to learn which accounts and cards exist. It stores **no** old transaction.

The newest message it sees becomes the **cutoff**, saved in a settings table. From
then on, only messages newer than the cutoff become transactions. This removes the
whole class of problems caused by seven months of stale history.

### 2. Accounts and cards still come from the old SMS

Discovery still walks every message, so the account list is complete on day one.
Debit cards still merge into the bank account behind them.

### 3. The app now asks the bank for the balance

New flow. You tap, the app asks the bank, the bank texts back, the app reads the
reply and turns it into an anchor. No typing.

**Two ways to ask, per account and for all accounts at once:**

| Way | Cost | Where |
|---|---|---|
| Missed call | Free at every bank | Accounts screen, Setup |
| SMS | Your normal message rate | Accounts screen, Setup |

Missed call is the default button because it is free everywhere.

**How the reply is matched.** Asking writes a row in `balance_requests` with the bank
and the account. When an SMS arrives from that bank within 15 minutes, the app treats
it as the answer and reads the balance out of it. This is far more accurate than
guessing from wording alone, because the app already knows it asked.

### Balance codes are editable, not hardcoded

I checked public sources and they **disagree**. One says Kotak is `9971056767`,
another says `9971056056`. One says HDFC wants `BAL`, another wants `HDFCBAL <last4>`.

So the app ships defaults but every field is editable in Setup. Use `{last4}` where a
bank wants your account digits. If a bank goes quiet, you fix the code in the app.
No rebuild needed.

Defaults shipped:

| Bank | SMS | To | Missed call |
|---|---|---|---|
| HDFC | BAL | 5676712 | 1800 270 3333 |
| Kotak | BAL | 9971056767 | 1800 274 0110 |
| SBI | BAL | 09223766666 | 09223766666 |
| ICICI | IBAL | 9215676766 | 022 3025 6767 |
| UCO | UCOBAL | 56161 | 1800 103 0123 |
| Axis | BAL | 5676782 | 1800 419 5959 |

UCO wants your mPIN after `UCOBAL`. Add it in Setup.

### New permissions
`SEND_SMS` and `CALL_PHONE`. Both are used only when you tap a button. Nothing is
ever sent on its own. There is still no internet permission.

### A bug the new tests caught
The first balance reader read `Avl Bal in your A/c XX2222 is Rs 4,120.50` as a balance
of **68**. It grabbed the account digits.

**Fix:** the reader now first demands a currency word before the number, and only falls
back to a bare number if no currency is present. Test: `readsCommonBalanceReplies`.

### Files changed
| File | Change |
|---|---|
| `data/Db.kt` | Added `Setting`, `BankCommand`, `BalanceRequest`. Version 3. |
| `data/Repo.kt` | Rewritten. Discovery only, cutoff, request matching. |
| `data/BalanceAsk.kt` | New. Sends the SMS or places the missed call. |
| `tools/rules.py` | Added the two balance-reply patterns. |
| `parse/Parser.kt` | Regenerated. Added `balanceFromReply`. |
| `ui/Vm.kt` | `discover`, `askBalance`, `askAllBalances`, `saveCommand`. |
| `ui/Screens.kt` | Ask-bank buttons, refresh-all card, code editor. |
| `MainActivity.kt` | Asks for the two new permissions. |
| `AndroidManifest.xml` | `SEND_SMS`, `CALL_PHONE`. |

### Tests
27 tests, all pass. Parser still reads 98.4% of the February corpus, which is now
used only to prove account discovery is correct.

---

## 2026-09-07 - version 2.1, field fixes

Three issues from real use on your phone. All three had a real cause.

### Issue 1 - the Kotak balance SMS arrived but was never read

Two separate bugs, both fixed.

**Bug A. The app opened the database twice.** The screens built one Room instance.
The SMS receiver built another. Two Room instances do not share change notices, so
anything the receiver saved never reached the screens. The two builders also disagreed
about migration, which could stop the receiver opening the database at all after an
upgrade.

Fix: one shared database, `PaisaDb.get(context)`. The receiver also no longer dies on
a bad message.

**Bug B. The balance reader gave up too early.** It used one regex with a 40 character
gap between the word "Balance" and the number. A real Kotak reply looks like this:

```
Available Balance in your Kotak Bank Account XXXXXX2222 is Rs.4,120.50
```

The gap there is 42 characters. So the reader found nothing.

Fix: it now finds the balance word first, then looks forward up to 140 characters for
the number. It prefers a number with a currency word. It never accepts digits attached
to a masked account. Tests: `kotakReplyWithALongGapIsRead`,
`theAccountNumberIsNeverMistakenForTheBalance`.

### Issue 2 - HDFC replied that the service is unavailable

Your error message told us the answer:

> This transaction is currently unavailable, Just type your query and send to
> 7308080808 to experience our New and Enhanced HDFC Bank SMSBanking services.

HDFC moved SMS banking to **7308080808**. The old 5676712 is dead.

Fix: HDFC now defaults to `bal` sent to 7308080808.

**Important.** HDFC SMS banking needs a one time registration. You do it at an HDFC ATM
or in net banking. Until then, only the missed call works.

### Issue 3 - SMS did not work for banks other than Kotak

Same reason. The shipped codes were stale or wrong. Updated after checking again:

| Bank | SMS | To | Missed call | Changed |
|---|---|---|---|---|
| HDFC | `bal` | **7308080808** | 1800 270 3333 | yes |
| Kotak | `BAL` | 9971056767 | 1800 274 0110 | no |
| SBI | `BAL` | 09223766666 | 09223766666 | no |
| ICICI | `IBAL` | 9215676766 | **9594612612** | call number |
| UCO | `UCOBAL` | 56161 | **09278792787** | call number |
| Axis | `BAL` | **56161600** | 1800 419 5959 | yes |

UCO's own account confirmed 09278792787. UCO also wants your mPIN after `UCOBAL`.

New button in Setup: **Reset codes to latest**. It puts these values back without
losing your other settings.

### New: you can now see why a message did not count

Guessing at this was the real problem. Every message the app receives from a bank is
now written to a log with what the app decided:

```
saved: DEBIT 40.0 HDFC:1111 by HDFC_UPI_OUT
balance 4120.5 saved to KOTAK:2222
older than the cutoff, not counted
waiting for a balance from HDFC, but this message has none
not a transaction (promotion, OTP or notice)
```

The log holds the last 200 messages and lives in Setup. **Share diagnostics** writes it
to a file with your accounts and codes, so you can send it to me. That turns a guess
into a fix.

### Other changes
- The balance reply window grew from 15 to 30 minutes.
- If a reply names an account, that account wins over the one we asked about.
- Setup now says plainly that missed call is free and needs no registration.

### Files changed
| File | Change |
|---|---|
| `data/Db.kt` | Added `RawLog`. Added the shared `PaisaDb.get`. Version 4. |
| `SmsReceiver.kt` | Uses the shared database. Never crashes on a bad message. |
| `ui/Vm.kt` | Uses the shared database. Added log, reset codes, share. |
| `data/Repo.kt` | Logs every bank message with the reason. New bank codes. |
| `tools/rules.py` | Balance reply patterns split into parts. |
| `tools/codegen.py` | Rewritten. It now checks its own output for balanced braces. |
| `ui/Screens.kt` | Message log, share button, reset codes button. |
| `AndroidManifest.xml` | FileProvider, so diagnostics can be shared. |

### Tests
32 tests, all pass. Parse rate on the February corpus is unchanged at 98.4%.
