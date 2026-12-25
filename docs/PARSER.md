# SMS parser

Rules live in `tools/rules.py`. That file is the **single source of truth**.
`tools/codegen.py` generates three files in `app/src/main/java/dev/piyush/paisa/parse/`
from it, so Python and Kotlin can never disagree:

- `BankParser.kt` - a debit/credit on a bank account, plus a debit card or FASTag tied to it.
- `CardParser.kt` - a credit card's own spend, payment, refund or statement.
- `ParserCommon.kt` - the shared plumbing both use: `Kind`/`AcctType`/`Parsed`, sender-to-bank
  lookup, noise filtering, the generic fallback's regexes.

A message is run through `CardParser.parse()` first, then `BankParser.parse()` - CardParser
only answers for a message it recognises as card-shaped, BankParser is the catch-all.

```bash
cd tools && python3 codegen.py && cp ParserCommon.kt BankParser.kt CardParser.kt ../app/src/main/java/dev/piyush/paisa/parse/
```

Banks covered: HDFC, Kotak, ICICI, SBI, UCO, Axis.

When no rule matches a message from a known bank, a generic extractor takes over. It
finds the amount by its currency word, the account by its masked number, and the
direction by the verb. That keeps the app working when a bank changes its wording.

