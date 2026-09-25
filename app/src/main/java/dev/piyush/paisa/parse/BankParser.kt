package dev.piyush.paisa.parse

// GENERATED FILE. Source of truth: tools/rules.py
// Regenerate with:  python3 tools/codegen.py

/**
 * Parses bank-account movement: debit/credit on the account itself, plus a
 * debit card or FASTag tied to it (never a credit card's own balance - see
 * CardParser for that) - and is also the catch-all of the two parsers.
 *
 * Call CardParser first; call this one only once CardParser has returned
 * null. Beyond its own BANK_RULES, [parse] also carries the generic fallback
 * for BOTH parsers (see the module docstring in codegen.py for why it can't
 * live in CardParser instead), guessing bank vs card from wording when
 * nothing bank-specific matched. For any message from a known bank that
 * survives the noise filter, [parse] always returns a [Parsed] - ending, when
 * even the guess fails, in a Kind.UNKNOWN/AcctType.NONE sentinel - so a real
 * message is never silently dropped as long as CardParser had first look.
 */
object BankParser {

    private val rules: List<Rule> = listOf(
        Rule("HDFC_RTGS_OUT", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""RTGS\s+txn\s+initiated:?\s*Of\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+from\s+your\s+HDFC\s+Bank\s+A/c\s+[xX]*(?<acc>\d{4,})"""), provisional = true, transferOut = true, tier = 0),
        Rule("HDFC_RTGS_CONFIRM", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""RTGS\s+Money\s+Deposited.*?INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?).*?To\s+(?<party>[^~]+)"""), ref = rx("""Txn\s*No\.?\s*:?\s*(?<ref>[A-Za-z0-9]+)(?![A-Za-z0-9])"""), confirms = "HDFC_RTGS_OUT", tier = 0),
        Rule("KOTAK_RTGS_IN", "KOTAK", Kind.CREDIT, AcctType.BANK, rx("""Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+credited\s+to\s+your\s+Kotak\s+Bank\s+a/c\s+[xX]*(?<acc>\d{4,})\s+via\s+RTGS\s+from\s+(?:beneficiary\s+)?(?<party>.+?)\.?(?:\s*UTR\b|\Z)"""), ref = rx("""UTR\s*Ref\.?\s*:?\s*(?<ref>[A-Za-z0-9]+)(?![A-Za-z0-9])"""), transferIn = true, tier = 0),
        Rule("HDFC_UPI_OUT", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""Sent\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+From\s+HDFC\s+Bank\s+A/C\s+[*xX]*(?<acc>\d{4,})\s+To\s+(?<party>.+?)\s+On\s+\d"""), tier = 10),
        Rule("HDFC_MANDATE_DR", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""UPI\s+Mandate:\s*Sent\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+from\s+HDFC\s+Bank\s+A/c\s+[*xX]*(?<acc>\d{4,})\s+To\s+(?<party>.+?)\s+\d"""), tier = 10),
        Rule("HDFC_CREDIT_ALERT", "HDFC", Kind.CREDIT, AcctType.BANK, rx("""Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+credited\s+to\s+HDFC\s+Bank\s+A/c\s+[xX]*(?<acc>\d{4,})(?:.*?from\s+VPA\s+(?<party>\S+))?"""), tier = 10),
        Rule("HDFC_DEPOSIT", "HDFC", Kind.CREDIT, AcctType.BANK, rx("""INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+(?:deposited\s+in|in)\s+HDFC\s+Bank\s+A/c\s+[xX]*(?<acc>\d{4,})"""), bal = balAvl, tier = 10),
        Rule("HDFC_DEBIT_UPD", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+debited\s+from\s+HDFC\s+Bank\s+(?:A/c\s+)?[xX]*(?<acc>\d{4,})"""), bal = balAvl, tier = 10),
        Rule("HDFC_NACH_DR", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+deducted\s+from\s+HDFC\s+Bank\s+A/C\s+No\.?\s*[xX]*(?<acc>\d{4,})\s+towards\s+(?<party>.+?)\s+UMRN"""), tier = 10),
        Rule("HDFC_OB_DR", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""Amt\s+Deducted!\s*Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+from\s+your\s+HDFC\s+Bank\s+A/c\s+[xX]*(?<acc>\d{4,})\s+for\s+(?<party>.+?)\s+via"""), tier = 10),
        Rule("HDFC_OB_PAY", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""Paid\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+For:\s*(?<party>.+?)\s+From\s+HDFC\s+Bank\s+A/c\s+[xX]*(?<acc>\d{4,})"""), tier = 10),
        Rule("HDFC_DC_ATM", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+withdrawn\s+from\s+HDFC\s+Bank\s+Card\s+[xX]*(?<acc>\d{4,})\s+at\s+(?<party>.+?)\s+on\s"""), bal = balAvl, viaCard = true, tier = 10),
        Rule("HDFC_DC_ATM2", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""Withdrawn\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+From\s+HDFC\s+Bank\s+Card\s+[xX]*(?<acc>\d{4,})\s+At\s+(?<party>.+?)\s+On\s"""), bal = balPlain, require = rx("""BLOCK\s+DC"""), viaCard = true, tier = 10),
        Rule("HDFC_DC_SPEND", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""Spent\s+(?<cur>INR|Rs\.?|(?<![A-Za-z])(?:USD|EUR|GBP|SGD|AUD|CAD|CHF|JPY|HKD|THB|MYR|NZD))\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+(?:On|From)\s+HDFC\s+Bank\s+Card\s+[xX]*(?<acc>\d{4,})\s+At\s+(?<party>.+?)\s+On\s"""), bal = balPlain, require = rx("""BLOCK\s+DC"""), viaCard = true, tier = 10),
        Rule("HDFC_DC_SPEND2", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""(?<cur>INR|Rs\.?|(?<![A-Za-z])(?:USD|EUR|GBP|SGD|AUD|CAD|CHF|JPY|HKD|THB|MYR|NZD))\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+spent\s+on\s+HDFC\s+Bank\s+Card\s+[xX]*(?<acc>\d{4,})\s+at\s+(?<party>.+?)\s+on\s"""), bal = balPlain, require = rx("""BLOCK\s+DC"""), viaCard = true, tier = 10),
        Rule("KOTAK_UPI_OUT", "KOTAK", Kind.DEBIT, AcctType.BANK, rx("""Sent\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+from\s+Kotak\s+Bank\s+A/?[Cc]\s+[xX]*(?<acc>\d{4,})\s+to\s+(?<party>.+?)\s+on\s"""), tier = 10),
        Rule("KOTAK_UPI_IN", "KOTAK", Kind.CREDIT, AcctType.BANK, rx("""Received\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+in\s+your\s+Kotak\s+Bank\s+A/?[Cc]\s+[xX]*(?<acc>\d{4,})\s+from\s+(?<party>.+?)\s+on\s"""), tier = 10),
        Rule("KOTAK_NACH_IN", "KOTAK", Kind.CREDIT, AcctType.BANK, rx("""INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+is\s+credited\s+to\s+your\s+Account\s+[xX]*(?<acc>\d{4,})\s+on\s+\S+\s+towards\s+(?<party>.+?)\s+Kotak"""), tier = 10),
        Rule("KOTAK_NEFT_IN", "KOTAK", Kind.CREDIT, AcctType.BANK, rx("""Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+credited\s+to\s+your\s+Kotak\s+Bank\s+a/c\s+[xX]*(?<acc>\d{4,})\s+via\s+NEFT\b(?:\s+from\s+(?:beneficiary\s+)?(?<party>.+?)\.?(?:\s*UTR\b|\Z))?"""), tier = 10),
        Rule("KOTAK_EMI_DR", "KOTAK", Kind.DEBIT, AcctType.BANK, rx("""INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+is\s+debited\s+from\s+Kotak\s+Bank\s+A/c\s+[xX]*(?<acc>\d{4,})\s+towards\s+(?<party>.{1,60})"""), tier = 10),
        Rule("KOTAK_EMI_DR2", "KOTAK", Kind.DEBIT, AcctType.BANK, rx("""Amount\s+of\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+has\s+been\s+debited\s+from\s+your\s+Kotak\s+bank\s+account\s+[xX]*(?<acc>\d{4,})\s+on\s+\S+\s+towards\s+(?<party>.{1,60})"""), tier = 10),
        Rule("KOTAK_PG_DR", "KOTAK", Kind.DEBIT, AcctType.BANK, rx("""Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+debited\s+from\s+A/C\s+[xX]*(?<acc>\d{4,})\s+via\s+Kotak\s+Bank\s+(?<party>PG)"""), tier = 10),
        Rule("KOTAK_DC_SPEND", "KOTAK", Kind.DEBIT, AcctType.BANK, rx("""(?<cur>INR|Rs\.?|(?<![A-Za-z])(?:USD|EUR|GBP|SGD|AUD|CAD|CHF|JPY|HKD|THB|MYR|NZD))\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+spent\s+(?:on|using)\s+Kotak\s+Bank\s+Debit\s+Card\s+[xX]*(?<acc>\d{4,})\s+(?:at|on)\s+(?<party>.+?)\s+on\s"""), bal = balAvl, viaCard = true, tier = 10),
        Rule("UCO_DR", "UCO", Kind.DEBIT, AcctType.BANK, rx("""A/c\s+[xX]*(?<acc>\d{4,})\s+Debited\s+with\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)"""), bal = balAvl, tier = 10),
        Rule("UCO_CR", "UCO", Kind.CREDIT, AcctType.BANK, rx("""A/c\s+[xX]*(?<acc>\d{4,})\s+Credited\s+with\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)"""), bal = balAvl, tier = 10),
        Rule("UCO_DR2", "UCO", Kind.DEBIT, AcctType.BANK, rx("""UCO\s+Bank\s+[Aa]/c\s+[xX]*(?<acc>\d{4,})\s+(?:has\s+been\s+Debited\s+with|is\s+debited\s+with)\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)"""), bal = balAvl, tier = 10),
        Rule("UCO_CR2", "UCO", Kind.CREDIT, AcctType.BANK, rx("""UCO\s+Bank\s+[Aa]/c\s+[xX]*(?<acc>\d{4,})\s+(?:has\s+been\s+Credited\s+with|is\s+credited\s+with)\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)"""), bal = balAvl, tier = 10),
        Rule("UCO_BAL", "UCO", Kind.BALANCE, AcctType.BANK, rx("""A/c\s+[\dxX]*(?<acc>\d{4,})\s+having\s+balance\s+Rs\.?\s*\.?(?<bal>-?\d[\d,]*(?:\.\d{1,2})?)"""), noAmount = true, tier = 10),
        Rule("SBI_UPI_DR", "SBI", Kind.DEBIT, AcctType.BANK, rx("""A/C\s+[xX]*(?<acc>\d{4,})\s+debited\s+by\s+(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+on\s+date\s+\S+\s+trf\s+to\s+(?<party>.+?)\s+Refno"""), tier = 10),
        Rule("SBI_UPI_CR", "SBI", Kind.CREDIT, AcctType.BANK, rx("""A/C\s+[xX]*(?<acc>\d{4,})\s+credited\s+by\s+(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+on\s+date\s+\S+"""), tier = 10),
        Rule("SBI_DR", "SBI", Kind.DEBIT, AcctType.BANK, rx("""A/?C\s+[xX]*(?<acc>\d{4,})\s+Debited\s+INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)"""), bal = balAvl, tier = 10),
        Rule("SBI_CR", "SBI", Kind.CREDIT, AcctType.BANK, rx("""A/?C\s+[xX]*(?<acc>\d{4,})\s+Credited\s+INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)"""), bal = balAvl, tier = 10),
        Rule("ICICI_DR", "ICICI", Kind.DEBIT, AcctType.BANK, rx("""(?:Acct|A/c|Account)\s+[xX]*(?<acc>\d{4,})\s+debited\s+(?:with|for)\s+(?:INR|Rs)\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)"""), bal = balAvl, tier = 10),
        Rule("ICICI_CR", "ICICI", Kind.CREDIT, AcctType.BANK, rx("""(?:Acct|A/c|Account)\s+[xX]*(?<acc>\d{4,})\s+credited\s+with\s+(?:INR|Rs)\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)"""), bal = balAvl, tier = 10),
        Rule("ICICI_FASTAG", "ICICI", Kind.DEBIT, AcctType.FASTAG, rx("""Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+paid\s+at\s+(?<party>.+?)\s+for\s+\w+\s+on\s.*?ICICI\s+Bank\s+FASTag"""), bal = balPlain, fastag = true, tier = 10),
        Rule("AXIS_UPI_DEBIT", "AXIS", Kind.DEBIT, AcctType.BANK, rx("""INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+debited\s+A/c\s+no\.?\s+[xX]*(?<acc>\d{4,})\s+\S+,\s+\S+\s+UPI/(?:P2A|P2M)/\d+/(?<party>.+?)\s+Not\s+you"""), tier = 10),
        Rule("AXIS_UPI_CREDIT", "AXIS", Kind.CREDIT, AcctType.BANK, rx("""INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+credited\s+A/c\s+no\.?\s+[xX]*(?<acc>\d{4,})\s+\S+,\s+\S+\s+IST\s+UPI/(?:P2A|P2M)/\d+/(?<party>[^/]+?)/.*?-\s*Axis\s+Bank"""), tier = 10),
        Rule("AXIS_IFT_CREDIT", "AXIS", Kind.CREDIT, AcctType.BANK, rx("""INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+credited\s+to\s+A/c\s+no\.?\s+[xX]*(?<acc>\d{4,})\s+on\s+\S+\s+at\s+\S+\s+IST\.\s+Info\s+-\s+"""), tier = 10),
        Rule("AXIS_DEBIT_NL", "AXIS", Kind.DEBIT, AcctType.BANK, rx("""Debit\s+INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+Axis\s+Bank\s+A/c\s+[xX]*(?<acc>\d{4,})\s+\S+\s+\S+\s+(?<party>.+?)\s+WhatsApp"""), tier = 10),
        Rule("KOTAK_DC_SPEND2", "KOTAK", Kind.DEBIT, AcctType.BANK, rx("""You've\s+spent\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+thru\s+Kotak\s+Bank\s+Debit\s+Card\s+[xX]*(?<acc>\d{4,})\s+at\s+(?<party>.+?)\s+on\s"""), bal = balAvl, viaCard = true, tier = 10),
        Rule("HDFC_CHQ_DR", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""Received\s+Chq#\s*\S+\s+of\s+INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+for\s+payment.*?Paid\s+from\s+your\s+HDFC\s+Bank\s+A/c\s+[xX]*(?<acc>\d{4,})"""), bal = balAvl, tier = 10),
        Rule("HDFC_RTGS_QUARANTINE", "HDFC", Kind.UNKNOWN, AcctType.BANK, rx("""RTGS\b.*?(?:Money|Amount|Amt)\s+(?:Deposited|Credited|Transferred)"""), quarantine = true, tier = 20),
        Rule("SBICARD_AUTODEBIT_DUE", "SBICARD", Kind.UNKNOWN, AcctType.BANK, rx("""SBI\s+Card\s+outstanding\s+of\s+Rs\.?\s*\d[\d,.]*\s+will\s+get\s+deducted\s+on\s+payment\s+due\s+date"""), quarantine = true, tier = 20),
    )

    /**
     * Rule ids by role, read off the list above rather than hand-listed, so the
     * reconciliation and reporting code never names a bank.
     */
    val provisionalRuleIds: Set<String> = rules.filter { it.provisional }.map { it.id }.toSet()
    val confirmationRuleIds: Set<String> = rules.filter { it.confirms != null }.map { it.id }.toSet()
    /**
     * Confirmation rule id -> the provisional rule it completes. A bank's completion
     * notice only ever names that same bank's initiation rule, which is what keeps
     * reconciliation from reaching across banks without any code comparing bank names.
     */
    val confirmsByRuleId: Map<String, String> =
        rules.filter { it.confirms != null }.associate { it.id to it.confirms!! }
    val transferOutRuleIds: Set<String> = rules.filter { it.transferOut }.map { it.id }.toSet()
    val transferInRuleIds: Set<String> = rules.filter { it.transferIn }.map { it.id }.toSet()

    /** Returns null when the message is not from a bank, or is pure noise. */
    fun parse(sender: String?, body: String?): Parsed? {
        val (bank, text) = preamble(sender, body) ?: return null

        for (r in rules) {
            if (r.bank != bank) continue
            if (r.require != null && !r.require.containsMatchIn(text)) continue
            val m = r.pattern.find(text) ?: continue

            val amount = if (r.noAmount) null else num(g(m, "amt"))
            val acc4 = if (r.fastag) "FASTAG" else last4(g(m, "acc"))

            var stated = num(g(m, "bal"))
            if (stated == null && r.bal != null) stated = grab(r.bal, text, "bal")
            val avl = r.avl?.let { grab(it, text, "avl") }

            val cur = currencyOf(g(m, "cur"))
            val party = g(m, "party")?.trim()
                ?.replace(Regex("""\s{2,}"""), " ")?.take(60)?.ifBlank { null }

            var conf = 1.0
            if (acc4 == null) conf -= 0.5
            if (amount == null && r.kind != Kind.BALANCE) conf -= 0.5
            if (cur != "INR") conf -= 0.4

            // Only a transfer rule looks for a reference. Reading one off every
            // message would let an unrelated alphanumeric token become a fake UTR.
            val wantsRef = r.confirms != null || r.transferOut || r.transferIn
            val ref = if (wantsRef) normRef(grabStr(r.ref ?: refPat, text, "ref")) else null

            return Parsed(r.id, bank, r.kind, r.acct, acc4, amount, cur, stated, avl,
                party, r.viaCard, round2(conf), false,
                transferRef = ref, provisional = r.provisional, confirms = r.confirms,
                transferOut = r.transferOut, transferIn = r.transferIn,
                quarantine = r.quarantine)
        }

        // Generic fallback, for both parsers - see the class doc for why it lives here.
        // Keeps the app working when a bank changes its wording.
        val am = gAmount.find(text)
        if (am != null) {
            val dr = gDebit.find(text)
            val cr = gCredit.find(text)
            val direction = when {
                dr != null && cr == null -> "DEBIT"
                cr != null && dr == null -> "CREDIT"
                dr != null && cr != null -> if (dr.range.first < cr.range.first) "DEBIT" else "CREDIT"
                else -> null
            }
            if (direction != null) {
                val isCard = gCard.containsMatchIn(text)
                val kind = when {
                    isCard && direction == "DEBIT" -> Kind.CARD_SPEND
                    isCard -> Kind.CARD_PAYMENT
                    direction == "DEBIT" -> Kind.DEBIT
                    else -> Kind.CREDIT
                }
                val acc4 = last4(gAccount.find(text)?.let { g(it, "acc") })
                // An explicit "debit card" mention is a debit/ATM card tied to a
                // real account, same as the named HDFC_DC_*/KOTAK_DC_* rules -
                // mark it viaCard so autoLinkCards() can still fold it into the
                // real account even though no specific rule recognised the
                // wording. Narrower than "any Card-shaped match": a real credit
                // card can also be captured via a bare "Card no. XXNNNN" that
                // never says "credit card" either, and must stay its own account.
                val viaCard = !isCard && gDebitCard.containsMatchIn(text)
                val stated = grab(balAvl, text, "bal") ?: grab(balPlain, text, "bal")
                return Parsed("GENERIC", bank, kind,
                    if (isCard) AcctType.CARD else AcctType.BANK,
                    acc4, num(g(am, "amt")), currencyOf(g(am, "cur")), stated,
                    grab(avlLimit, text, "avl"), null, viaCard,
                    if (acc4 != null) 0.7 else 0.45, true)
            }
        }

        return Parsed(null, bank, Kind.UNKNOWN, AcctType.NONE, null, null, "INR",
            null, null, null, false, 0.0, false)
    }
}
