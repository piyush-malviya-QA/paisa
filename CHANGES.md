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

## 2026-09-07 - version 2.2, new look, home screen widget, account editing

Three pieces of work: a proper theme, a balance widget, and the ability to add,
delete and retype accounts by hand.

### The look

The app had one hardcoded `lightColorScheme()` and three hardcoded colours,
`GREEN`, `RED` and `AMBER`, that were only legible on a white background. There was
no dark mode at all.

`ui/Theme.kt` replaces both. A full Material 3 scheme in light and dark built on a
deep emerald, and a `MoneyColors` set carried through `LocalMoneyColors` so an
amount stays readable on either background. Amounts use tabular figures so a column
of numbers lines up on the decimal point.

**Dynamic colour is off by default.** It was on first. The wallpaper palette fought
the green and red that the money semantics depend on: indigo buttons beside green
account chips. The parameter is still there for anyone who wants it.

The screens keep the same five tabs and the same flows. Home leads with one balance
instead of a 2x2 tile grid, accounts carry a bank monogram, transactions group by day
with the day's spend in the header, and empty states say something useful.

### The widget

`widget/BalanceWidget.kt`, built with Glance. It shows the total across every bank
account and each account under it with a confirmed, estimated or needs-balance dot.
It resizes, collapses to the total alone when short, and opens the app when tapped.

**Its refresh button only recomputes from the database.** It never texts or calls a
bank. That stays a deliberate tap inside the app, because it costs money.

`data/Portfolio.kt` was lifted out of `Vm.build()` so the app and the widget compute
the same rollup. There is now one answer to "how much is in my bank accounts".

**A bug worth recording.** The first version loaded its data outside `provideContent`.
Glance's `updateAll` recomposes the existing composition, so it replayed the value
captured once and the widget silently never changed. It compiled and looked correct;
only putting a real transaction through the emulator caught it. The data is now read
inside the composition.

### Adding, deleting and retyping accounts

**Add.** A dialog in Setup. It builds the id with the same `accountId()` function
discovery uses, so a hand-typed account and its first real SMS meet up instead of
becoming two accounts. That is the point: a card can carry its credit limit before
the first message ever arrives.

**Delete.** An account id is only `bank:last4`, and both discovery and every incoming
message create one on sight. A plain delete would last until the next SMS from that
bank. So a deleted id is remembered in a `deletedAccounts` setting, and discovery and
ingest skip it. The message log says `account SBI:4444 was deleted, not counted`
rather than dropping it silently. Re-adding the account undoes the deletion.

The list lives in the settings table, not a new column on `accounts`. The database
falls back to a destructive migration, so a schema bump would wipe real user data.

**Retype.** The old two-step, pick "Bank account" then answer "is this a debit card of
another account?", meant anything the parser tagged as a card was stuck as a credit
card. There is now one choice of four: bank account, credit card, debit card, wallet.
A debit card reveals a picker for the account it spends from, and commits nothing
until one is chosen, because a debit card is that link and guessing it would move
money to the wrong account.

**Changing the type rewrites the stored transaction kinds.** `Balance.sign()` counts
`CARD_*` only for a credit card and `DEBIT`/`CREDIT` only for everything else. Without
the remap an account keeps its history but stops counting it, and the balance goes
quietly wrong. Converting a card to a debit card maps `CARD_SPEND` to `DEBIT` and
`CARD_PAYMENT`/`CARD_REFUND` to `CREDIT`; the reverse direction maps back.

### Files

| File | What changed |
|---|---|
| `ui/Theme.kt` | New. Light and dark schemes, money colours, shapes, type. |
| `ui/Screens.kt` | Rebuilt against the theme. Add dialog, delete, four-way type picker. |
| `MainActivity.kt` | `PaisaTheme`, edge to edge, filled icons on the selected tab. |
| `data/Portfolio.kt` | New. The account rollup, shared by the app and the widget. |
| `widget/BalanceWidget.kt` | New. The Glance widget. |
| `widget/BalanceWidgetReceiver.kt` | New. Provider plus `refreshBalanceWidget`. |
| `data/Repo.kt` | `accountId`, `DeletedAccounts`, manual add, delete with suppression. |
| `data/Db.kt` | Delete and kind-remap queries. No schema change, still version 4. |
| `ui/Vm.kt` | Uses `Portfolio`. Add, delete, `setAccountShape`. Widget refresh. |
| `parse/Parser.kt` | `knownBanks`, so the add dialog is not a second hardcoded list. |
| `SmsReceiver.kt` | Refreshes the widget after a message lands. |
| `res/values-night/` | New. Night theme and window background. |
| `test/PortfolioTest.kt` | New. 7 tests on the shared rollup. |
| `test/AccountEditTest.kt` | New. 11 tests on ids, the delete list, and the kind remap. |

### Tests
50 tests, all pass. The delete cascade itself is SQL in the DAO and this project has
no instrumented test setup, so that part is covered only by the emulator run, not by
a test. Worth adding if it grows.

## 2026-09-08 - version 2.3, the home screen stops repeating the accounts tab

Home rendered `AccountCard` over `ui.banks`, `ui.cards` and `ui.wallets`. So did the
Accounts tab. Same cards, same lists, same state, roughly ninety percent the same
screen. Home now answers what the Accounts tab cannot: where the money went, who
received it, and whether this month is worse than the last one.

The account and card list is gone from Home entirely. The Accounts tab still has it.

### No spending categories

Deliberately. Categorising food and travel needs a merchant dictionary that is wrong
for a third of Indian merchants, and it needs the user to correct it forever. The two
axes used instead are already in the stored messages: **time**, and **who was paid**.

### `data/Payee.kt`, working out who was paid

`Txn.party` was already there but is thin. Only 27 of the 48 parser rules have a
`(?<party>)` group, so every UCO row, every SBI credit and every plain ICICI bank
debit arrives with no payee. What is captured is raw: `SWIGGY`, `Swiggy Ltd` and
`PAYTM*SWIGGY 8842119` are one shop written three ways.

`Payees.canonical` strips the payment gateway prefix, the rail prefix and the
reference number, drops company suffixes, and produces one stable key. A UPI handle
or a bare phone number is marked a person; everything else a shop.

`Payees.recover` reads a payee out of `Txn.body` when the parser captured none. The
full message text is stored on every row, so this needed no inbox re-read, no new
permission, and no schema change. **Nothing is written back to the database.** Room
here runs `fallbackToDestructiveMigration(true)`, so adding a column would wipe the
user's history. The payee is worked out at read time and held in a `PayeeCache`,
because a payee never changes once a row is written.

Coverage is shown on screen rather than hidden. If names only account for 70% of the
month's spending, the card says so.

### `data/Insights.kt`, everything else the home screen shows

Plain Kotlin beside `Portfolio.kt`, for the same reason that file gives: no Android
in it, so every figure on the home screen is testable without a device.

It produces the payee totals, the risers and fallers against last month, the running
spend curve for both months, the month bars, the daily strip, the people-and-shops
split, who paid you, the month-end projection, the no-spend day count, and the repeat
payment list.

**Repeat payments are found without a category.** A payee qualifies when it appears in
three or more different months, its amounts stay within 15% of their middle value, and
the gaps between them sit near a month. That catches rent, an EMI and a subscription
without ever asking what the money was for. A qualifying payee that has not appeared
this month, past its usual day, is reported as missing.

**The month is compared at matching pace.** Comparing eight days against a full month
would say spending had halved every single month. This month day 1 to today is
compared against last month day 1 to the same day.

### A bug fixed: the card bill was counted twice

`spentThisMonth` was `DEBIT` plus `CARD_SPEND`. Paying a credit card bill sends two
messages, a `DEBIT` from the bank and a `CARD_PAYMENT` on the card, and the purchases
that bill settles were already counted as `CARD_SPEND`. So every card bill payment was
added to the month a second time. On a card-heavy month that roughly doubled the
figure.

`Insights.cardBillIds` gives each card payment at most one bank debit of the same
amount within three days, and that debit stops counting as spending. `Vm.build` uses
it too, so the "Spent this month" tile is now right as well. The home screen says how
many rows it left out rather than removing them silently.

### `ui/Charts.kt`

Paisa ships no charting library and adding one for five shapes would cost more than it
returns. The daily strip and the two-month curve are drawn straight onto a Compose
`Canvas`; the month bars, the rank bars and the split bars are built from boxes,
because those need real text beside them. Colours come from the caller so light and
dark both work, every chart carries a spoken description because a `Canvas` is silent
to a screen reader, and every chart survives empty input.

### Nothing appears before it is true

There is no inbox backfill. Paisa still records nothing older than its first scan, so
on a fresh install there is no last month to compare against. Rather than draw a chart
from two days of data, each section hides until it has enough, and a card at the
bottom says what is still being collected and how long Paisa has been watching.

Day one gives payees, in against out, people against shops, who paid you and the
daily strip. Month two adds the comparison, the curve, the risers and fallers and the
month bars. Month three adds repeat payments.

### Tests

`PayeeTest` (15) and `InsightsTest` (24). They cover the three spellings of one shop,
the reference number that used to split a payee in two, a time of day never being
mistaken for a payee, payee recovery from real UCO, VPA and mandate message shapes,
the card bill not being counted twice, the pace-matched comparison, repeat detection
hitting and missing, and empty input producing an empty result. 89 tests pass.

## 2026-09-08 - version 2.4, Setup edits wait for Save

Every box in a Setup row was live. The name and the credit limit were editable the
moment the row opened, the shape chips, the parent chips and the hide checkbox wrote
straight to the database on a tap, and Save gave no sign that anything had happened.
Nothing on screen told a typed edit apart from a saved one.

### Read only until Edit

A Setup row now shows what is stored, as plain labelled lines, with an **Edit**
button. Edit takes a copy of the account. Every control changes only that copy.
**Save** writes the copy and puts the row back to read only. **Cancel** throws the
copy away. The balance enquiry codes work the same way.

Save now also says "Saved <name>." in the snackbar, so there is an answer to "did
that go in".

Save is disabled, with the reason shown, when the name is blank, when a debit card
has no account to spend from, or when the credit limit is not a number. The old
screen let a debit card chip commit nothing and still look saved.

### A bug fixed: half of an edit used to vanish

`rename`, `setLimit`, `setHidden` and `setAccountShape` were four separate functions,
and the Save button called several of them one after another. Each one copied the
same `Account` row it was handed and wrote the **whole row** back, on its own
coroutine. Whichever write landed last erased the others.

So renaming a credit card and changing its limit in one go kept only one of the two,
and which one was a race. That is very likely what "the save button does nothing"
looked like.

The four are replaced by one `Vm.saveAccount`, which applies every field in a single
`updateAccount`. One write cannot lose half of itself. The transaction kind remap
that a type change needs is still done first, unchanged. `setLink` and `setType` had
no callers at all and are gone.

### `ui/AccountShape.kt`

`Shape`, `shapeOf`, `shapeLabel` and the new `AccountDraft` and `CommandDraft` moved
out of `Screens.kt` into a file with no Compose in it. Turning a shape back into the
two database fields is where a wrong answer moves somebody's money to the wrong
account, so it is now plain Kotlin a unit test can reach.

### Tests

`SetupEditTest`, 15 tests: a draft opening on exactly what is stored, each shape
mapping to its two database fields, the parent being dropped when a debit card
becomes something else, the limit being dropped when a credit card does, a limit
typed with commas still reading, and each thing that blocks Save. 104 tests pass.

## 2026-09-08 - version 2.5, security hardening for the Play Store

### What was built
The app already kept everything on the phone. It did not protect what it kept.
This build closes that gap: the database is encrypted, the app locks itself, the
diagnostics file leaves redacted, and the release build is signed with a real key.

### Files created

| File | What it does |
|---|---|
| `security/SecureStore.kt` | Seals small values with an AES key that never leaves the Android Keystore. |
| `security/DbKey.kt` | The 32 random bytes that unlock the database, kept in `SecureStore`. |
| `data/DbCrypto.kt` | Converts an old plaintext `paisa.db` through SQLCipher's export, once. |
| `security/PinHash.kt` | PBKDF2 with a random salt. The PIN itself is never stored. |
| `security/AttemptLimiter.kt` | Doubling wait after wrong PINs. The count is kept on disk. |
| `security/LockPolicy.kt` | Decides when to lock. Knows the app's own hand-offs from the user leaving. |
| `security/AppLock.kt` | Holds the lock state and follows the process lifecycle. |
| `ui/LockScreen.kt` | PIN setup, unlock with fingerprint or PIN, change PIN. |
| `data/Redact.kt` | Digits become 9, accounts become labels, for the shared log. |
| `proguard-rules.pro` | Keep rules for SQLCipher's JNI classes and the Room entities. |
| `test/PinHashTest.kt` | 6 tests. |
| `test/AttemptLimiterTest.kt` | 8 tests. |
| `test/LockPolicyTest.kt` | 6 tests. |
| `test/RedactTest.kt` | 8 tests. |

### Files changed

| File | Change |
|---|---|
| `data/Db.kt` | Opens through SQLCipher. Runs the one-time conversion first. |
| `MainActivity.kt` | Now a `FragmentActivity`, sets `FLAG_SECURE`, wraps the app in `LockGate`. |
| `ui/Vm.kt` | `shareLog` redacts, writes to `cache/diagnostics`, clears old files on start. |
| `ui/Screens.kt` | Security section, and a dialog that says what the shared file contains. |
| `data/BalanceAsk.kt` | Announces the dialer hand-off so a missed call does not force a re-unlock. |
| `res/xml/file_paths.xml` | Was the whole cache directory. Now only `diagnostics/`. |
| `build.gradle.kts` | R8 on, real signing config, SQLCipher and biometric dependencies. |
| `README.md` | Security section, release signing steps, Play data safety answers. |

### Design decisions and why

**1. The Keystore key does not require the user to be present.**
`setUserAuthenticationRequired(false)` looks like the weaker choice and is the only
correct one here. `SmsReceiver` writes a transaction while the app is locked. A key
that needed a fingerprint first would drop every message that arrived behind the
lock screen, and the user would never know.

**2. The app locks at once, with one named exception.**
A grace period after leaving is exactly the window in which someone who picked up
the phone reads the balances. So leaving locks immediately. Paisa's own hand-offs,
the dialer for a missed call balance and the share sheet, are announced through
`AppLock.expectHandoff()` first, and only those come back unlocked. A hand-off the
user wanders away from still locks after a minute.

**3. Redaction keeps the shape and drops the values.**
The diagnostics file exists to debug the parser, and the parser only reads shape:
where the amount sits, how the account is written, which words surround them. So
every digit becomes a 9 and every account becomes a label. A redacted line still
reproduces the bug. It no longer says whose money it was.

**4. An unreadable key wipes rather than bricks.**
If the Keystore can no longer unwrap the passphrase, the old database can never be
opened again. The app deletes it and rescans the inbox, because the inbox is the
real source of truth. The user loses review corrections, not their history.

**5. No fallback to the debug key.**
A missing signing config now yields an unsigned release. Every Android install
shares the debug key, so a release signed with it is worse than no release.

**6. SQLCipher is pinned to 4.13.0.**
It is the newest release that still asks for `androidx.sqlite` 2.2.0, which resolves
cleanly against what Room 2.7.1 brings. 4.14.0 and later force a newer
`androidx.sqlite`, and 4.18.0 forces a Kotlin standard library ahead of this
project's compiler.

### Tests
28 new tests on the parts that can run on the JVM: the PIN hash, the lockout, the
lock policy and the redaction. All pass. The encryption itself, the biometric
prompt and `FLAG_SECURE` need a device, and are listed as manual checks in the
README.

## 2026-09-24 - version 2.5.1, only bank messages are logged

### What changed
| File | Change | Why |
|---|---|---|
| `data/Repo.kt` | `ingest()` drops a message from a non-bank sender before the log | Personal SMS never belonged in the log |
| `ui/Vm.kt` | Manual entry with a non-bank sender says so in a snackbar | It no longer leaves a log row to point at |
| `ui/Vm.kt` | The diagnostics file skips non-bank rows and redacts the sender | Rows kept by older versions stay on the phone |

### Why
Every SMS used to be logged, including personal texts and OTPs. Those went out in the
diagnostics file with the words intact and the sender's phone number unredacted.
Backfill re-reads the whole inbox on every open and the log has no dedup, so the
same personal messages were logged again each time and pushed bank rows out of the
200-row cap. A bank sender Paisa does not recognise yet is no longer logged; adding
it to `BankSenders` is the fix for that case.

## 2026-09-24 - update checker (version bump pending)

### What changed
| File | Change | Why |
|---|---|---|
| `AndroidManifest.xml` | Adds `INTERNET`, scoped by comment to the update check alone | First network permission the app has ever requested |
| `update/UpdateChecker.kt` | New. Fetches `latest.json` from GitHub Releases, compares `versionCode`, returns a result | The only file in the app allowed to touch a networking API |
| `update/UpdateCheckerPrefs.kt` | New. Plain SharedPreferences on/off flag, default on | Lets the user turn network access back off entirely |
| `MainActivity.kt`, `ui/SetupScreen.kt` | Wires the check into app open, adds a "Check for updates" toggle and dialog, and updates the permission-gate copy | Surfaces the update and its off-switch |
| `data/Brands.kt`, `ui/SetupScreen.kt` (doc comments) | Rewrites "no INTERNET permission" rationale comments to reference the new, narrow exception | Keeps in-code claims accurate |
| `README.md` | Updates the intro, the Play Store data-safety table, and the permissions paragraph; adds a "Publishing a direct-APK release" section | Public privacy claims and release docs must match the code |

### Why
Added an optional, disableable update checker that contacts GitHub only — the
first INTERNET permission the app has ever requested. No financial data, SMS
content, or transaction history leaves the device; turning the new "Check for
updates" toggle off in Setup returns the app to zero network activity.

A GitHub Actions release/CI pipeline (including a self-hosted runner and,
briefly, a Firebase App Distribution step) was built and tested alongside
this, but GitHub Actions turned out to be unusable on this account: billing
is locked, and — confirmed by testing — that blocks Actions from dispatching
*any* run at the account level, self-hosted runners included. That work was
reverted; cutting a release is a manual `tools/release.sh` + `gh release
create` process for now (see the README), to revisit if Actions becomes
available again.

## 2026-09-24 - version 2.7, first cut with the update checker

### What changed
Bumped to `versionCode = 10`, `versionName = "2.7"` and published as a GitHub
Release (`v2.7`) with `app-release.apk` and `latest.json` attached, following
the manual process above.

### Known limitation
`piyush-malviya-QA/paisa` is currently a **private** repo. The anonymous URL
`UpdateChecker.kt` fetches confirmed 404s without repo access, so the update
checker cannot actually find this (or any future) release for a real user,
and the Release page isn't publicly downloadable either. Left as-is
deliberately for now; revisit (likely: making the repo public) before relying
on this release for anyone outside repo collaborators.

## 2026-09-25 - foreign-currency charges are converted to rupees automatically

### What changed
| File | Change | Why |
|---|---|---|
| `tools/rules.py`, `tools/codegen.py`, `tools/parser.py`, `parse/*.kt` (regenerated) | A shared `CUR` token (INR, Rs, or USD, EUR, GBP, SGD, AUD, CAD, CHF, JPY, HKD, THB, MYR, NZD) on the ICICI, HDFC, Axis, SBI Card and Kotak card-spend rules and on the generic fallback; `currencyOf()` normalises it | Only ICICI recognised a currency, and only USD; the fallback stamped every message INR |
| `data/Db.kt` | `Txn` gains `originalAmount` and `fxRate`; database version 12, `MIGRATION_11_12`; queries for the conversion pass | Keeps the printed foreign figure beside the rupee one |
| `data/Fx.kt` | New. Currency list, `convert`, `autoRate`, `chargedFromLimit` | Pure, tested rules for pricing a foreign charge |
| `net/FxRates.kt` | New. The day's rate into rupees (Frankfurter, ECB reference rates) | The market rate, and the check on the card's own figure |
| `data/Repo.kt` | `convertForeign()` runs after every stored message and on every app open | The conversion happens by itself |
| `ui/Vm.kt`, `ui/TxnScreen.kt` | "Change currency" in the transaction menu, with Undo; rows show the rupee figure with `$23.60` beneath, or "not in ₹ yet" while offline | A way to correct or override the automatic figure |
| `AndroidManifest.xml`, `README.md`, `MainActivity.kt`, other comments | Privacy wording names the rate lookup as the second network use | Public claims must match the code |

### Why
`USD 23.60 spent using ICICI Bank Card XX7008 … Avl Limit: INR 1,13,185.17`
parsed as `currency = USD`, but its 23.60 was stored as the amount and counted
as ₹23.60 in spend, budgets and insights. The row also printed "₹23.60".

`amount` is now always the rupee figure, so balances, spend, budgets, insights
and widgets need no change of their own. When a foreign charge is stored, the app
prices it straight away:

1. If the card's previous message stated its available limit, the drop between
   the two is exactly what the bank billed in rupees, forex markup included. It is
   used when it sits within 0.95x-1.12x of the market rate; outside that band
   something else moved the limit (a payment, a missed SMS) and it is ignored.
2. Otherwise the ECB market rate for the transaction's day.
3. Offline, the row stays at its printed figure, flagged "not in ₹ yet", and the
   next SMS or app open tries again. One failed lookup pauses lookups for two
   minutes, so a burst of messages costs one timeout.

Rows stored before this version are priced on the first app open. A conversion
the user made by hand, or setting a row back to INR, is never overwritten.

### Privacy
The rate lookup is the app's second network use. It runs only when a charge in
another currency exists, and sends a currency code and a date - no amount,
account, merchant or message text.

## 2026-09-26 - categories, and search across the whole history (version bump pending)
## 2026-09-26 - network-use audit fixes

### What changed
| File | Change | Why |
|---|---|---|
| `data/Db.kt` | `categories` and `payee_categories` tables, `Txn.categoryId`; database version 13, `MIGRATION_12_13` | Somewhere to keep the user's categories and payee rules |
| `data/Categories.kt` | New. `CategoryResolver`, the default list, month breakdown, movers, drill-down | Pure and tested, like `Insights` |
| `data/TxnSearch.kt` | New. `TxnFilter`, `TxnSearch.apply`, day sections | Search and filters for Activity, over the full history |
| `data/Insights.kt` | `compute` takes an optional resolver; `byCategory`, `categoryCoverage`, `categoryMovers` | The Home cards |
| `data/Repo.kt` | `seedCategoriesOnce()` | Default categories on fresh installs and upgrades alike |
| `ui/Vm.kt` | `activity` flow replaces `recent(400)`; `txnFilter`; category actions with Undo | Activity is no longer capped at 400 rows |
| `ui/TxnScreen.kt`, `ui/CategoryPicker.kt` | Search field, filters dialog, active-filter chips, result summary, Jump to month; "Set category" in the transaction menu | The screens |
| `ui/HomeScreen.kt`, `ui/CategoryScreen.kt` | "Where it went" and "Category changes" cards; a six-month drill-down per category | Category insights |
| `ui/CategoriesScreen.kt`, `ui/SetupScreen.kt`, `MainActivity.kt` | Setup, Categories: add, rename, delete | Editable categories |

### Why categories now
Until now `Insights.kt` said there were no spending categories "and none are wanted":
time and payee were the only two ways to split spending. The user asked for them. They
are still never guessed. A category is set by hand, and it is resolved when a row is
read, so:

- A row's own choice wins. Otherwise the payee's rule applies, and otherwise the row is
  uncategorised.
- "Apply to everything from Swiggy" writes one rule. No row is rewritten, so the rule
  covers Swiggy's whole history and the next order automatically.
- A single payment can be taken out of its payee's rule. The row then stores
  `TxnFilter.UNCATEGORIZED`, because a plain null would fall straight back to the rule.
- Only spends can carry a category. Category totals use the same exclusions as the month
  figure (card-bill debits, transfers between your own accounts), so they always add up
  to it. `CategoriesTest` checks this.

Defaults are seeded by `Repo.seedCategoriesOnce()`, not by the migration, because a
fresh install never runs a migration. A settings flag makes deleting a default stick.

### Activity
Activity used to show only the latest 400 rows. It now lists the whole history. Every
row was already in memory for the home rollup, so this costs no extra query, and the
grouping into days moved off the main thread. A search that reads as an amount ("450",
"₹1,200") matches the amount only. Matching it against message text would also hit every
reference number that contains those digits.

### Tests
`CategoriesTest` (10), `TxnSearchTest` (11) and `CategoryMigrationTest` (1) are new.
All 282 unit tests pass.

| `net/FxRates.kt`, `update/UpdateChecker.kt` | Both requests send `User-Agent: Paisa` instead of Android's default | The default names the phone model and Android version to every server asked |
| `ui/SetupScreen.kt` | "Check for updates" no longer says it checks GitHub; new "Exchange rates" card says when and what the rate lookup sends | The copy was stale since the move to the download server, and the rate lookup had no mention in the app |
| `update/UpdateCheckerPrefs.kt`, `update/UpdateChecker.kt` (comments) | No longer claim turning updates off means zero network use; the placeholder URL's effect is spelled out | Stale since the exchange-rate lookup |

### Known limitation
`LATEST_JSON_URL` is still the `REPLACE_WITH_BLOB_PUBLIC_HOST` placeholder, so
every update check fails silently and no update notice can show. It needs the
real object URL `tools/publish_download.sh` prints on its first upload.
