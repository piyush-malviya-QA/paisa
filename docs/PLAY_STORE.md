# Play Store answers

**Permissions.** Google allows `READ_SMS` and `RECEIVE_SMS` for budget apps under
the "SMS-based money management" exception, declared on the Permissions
Declaration form. The app does not request `SEND_SMS` or `CALL_PHONE` — a
balance the inbox never states is typed in by hand instead of the app asking
the bank for it, so there is nothing to describe or justify beyond the two
SMS-reading permissions. INTERNET is also requested, for the optional update
check (`UpdateChecker.kt`) and for the exchange rate fetched
for a charge made in another currency (`FxRates.kt`) — neither reads or
transmits any of the data covered by the SMS permissions.

**Data safety form.** Answer it like this:

| Question | Answer |
| --- | --- |
| Data collected | Financial info (transactions, balances) and Messages (SMS) |
| Shared with third parties | No |
| Transmitted off the device | No app data. The app requests `INTERNET` only to check for a newer version (optional, can be disabled in Settings) and, for a charge made in another currency, to fetch that day's exchange rate (the request carries a currency code and a date, no amount or account); neither shares anything about you or your data. |
| Encrypted in transit | Not applicable, nothing is sent |
| Encrypted at rest | Yes, SQLCipher with a Keystore held key |
| Can the user request deletion | Yes, from Setup: clear activity, clear log, delete an account |

[SECURITY.md](SECURITY.md) is the evidence behind those answers.

This build can also be installed directly as an APK.
