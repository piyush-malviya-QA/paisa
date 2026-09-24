package dev.piyush.paisa.parse

// GENERATED FILE. Source of truth: tools/rules.py
// Regenerate with:  python3 tools/codegen.py

/**
 * Parses a credit card's own SMS: a spend, a payment towards it, a refund, or
 * a statement (never a debit-card spend against a bank account - see
 * BankParser for that).
 *
 * A pure rule matcher, deliberately with no fuzzy fallback of its own - see
 * the module docstring in codegen.py for why. [parse] returns null for
 * anything that isn't an explicit CARD_RULES match, including a message from
 * an unknown sender, pure noise, or unseen wording (BankParser's generic
 * fallback catches an unseen card format instead). Call this one first;
 * BankParser is the catch-all once this returns null.
 */
object CardParser {

    private val rules: List<Rule> = listOf(
        Rule("HDFC_CC_SPEND", "HDFC", Kind.CARD_SPEND, AcctType.CARD, rx("""Spent\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+(?:On|From)\s+HDFC\s+Bank\s+Card\s+[xX]*(?<acc>\d{4,})\s+At\s+(?<party>.+?)\s+On\s"""), require = rx("""BLOCK\s+CC"""), tier = 10),
        Rule("HDFC_CC_SPEND2", "HDFC", Kind.CARD_SPEND, AcctType.CARD, rx("""Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+spent\s+on\s+HDFC\s+Bank\s+Card\s+[xX]*(?<acc>\d{4,})\s+at\s+(?<party>.+?)\s+on\s"""), require = rx("""BLOCK\s+CC"""), tier = 10),
        Rule("HDFC_CC_TXN", "HDFC", Kind.CARD_SPEND, AcctType.CARD, rx("""Txn\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+On\s+HDFC\s+Bank\s+Card\s+[xX]*(?<acc>\d{4,})\s+At\s+(?<party>.+?)\s+(?:by\s+UPI\s+\S+\s+)?On\s+\d"""), require = rx("""BLOCK\s+CC"""), tier = 10),
        Rule("HDFC_CC_PAY1", "HDFC", Kind.CARD_PAYMENT, AcctType.CARD, rx("""PAYMENT\s+OF\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+RECEIVED\s+TOWARDS\s+YOUR\s+CREDIT\s+CARD\s+ENDING\s+WITH\s+(?<acc>\d{4,})"""), avl = avlLimit, tier = 10),
        Rule("HDFC_CC_PAY2", "HDFC", Kind.CARD_PAYMENT, AcctType.CARD, rx("""Payment\s+of\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+was\s+credited\s+to\s+your\s+card\s+ending\s+(?<acc>\d{4,})"""), tier = 10),
        Rule("HDFC_CC_PAY3", "HDFC", Kind.CARD_PAYMENT, AcctType.CARD, rx("""Online\s+Payment\s+of\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+vide\s+Ref#\s*\S+\s+was\s+credited\s+to\s+your\s+card\s+ending\s+(?<acc>\d{4,})"""), tier = 10),
        Rule("HDFC_CC_DUE", "HDFC", Kind.CARD_STATEMENT, AcctType.CARD, rx("""Amt\s+Due:\s*Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+on\s+HDFC\s+Bank\s+Credit\s+Card\s+[xX]*(?<acc>\d{4,})"""), tier = 10),
        Rule("HDFC_CC_STMT", "HDFC", Kind.CARD_STATEMENT, AcctType.CARD, rx("""HDFC\s+Bank\s+Credit\s+Card\s+[xX]*(?<acc>\d{4,})\s+Statement:\s*Total\s+due(?:\s+amt)?:\s*Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)"""), tier = 10),
        Rule("ICICI_CC_SPEND1", "ICICI", Kind.CARD_SPEND, AcctType.CARD, rx("""(?<cur>INR|USD|Rs\.?)\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+spent\s+using\s+ICICI\s+Bank\s+Card\s+[xX]*(?<acc>\d{4,})\s+on\s+\S+\s+on\s+(?<party>.+?)\."""), avl = avlLimit, tier = 10),
        Rule("ICICI_CC_SPEND2", "ICICI", Kind.CARD_SPEND, AcctType.CARD, rx("""(?<cur>INR|USD|Rs\.?)\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+spent\s+on\s+ICICI\s+Bank\s+Card\s+[xX]*(?<acc>\d{4,})\s+on\s+\S+\s+at\s+(?<party>.+?)\."""), avl = avlLimit, tier = 10),
        Rule("ICICI_CC_PAY", "ICICI", Kind.CARD_PAYMENT, AcctType.CARD, rx("""Payment\s+of\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+has\s+been\s+received\s+on\s+your\s+ICICI\s+Bank\s+Credit\s+Card\s+[xX]*(?<acc>\d{4,})"""), tier = 10),
        Rule("ICICI_CC_REFUND", "ICICI", Kind.CARD_REFUND, AcctType.CARD, rx("""(?:Reversal\s+of\s+)?Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+(?:cashback\s+)?credited\s+to\s+ICICI\s+Bank\s+Credit\s+Card\s+[xX]*(?<acc>\d{4,})"""), tier = 10),
        Rule("ICICI_CC_STMT", "ICICI", Kind.CARD_STATEMENT, AcctType.CARD, rx("""ICICI\s+Bank\s+Credit\s+Card\s+[xX]*(?<acc>\d{4,})\s+Statement.*?Total\s+of\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)"""), tier = 10),
        Rule("ICICI_CC_REVERSED", "ICICI", Kind.CARD_REFUND, AcctType.CARD, rx("""transaction\s+of\s+(?<cur>INR|USD|Rs\.?)\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+on\s+ICICI\s+Bank\s+Credit\s+Card\s+[xX]*(?<acc>\d{4,})\s+at\s+(?<party>.+?)\s+dated.*?has\s+been\s+reversed"""), avl = avlLimit, tier = 10),
        Rule("HDFC_CC_REVERSED", "HDFC", Kind.CARD_REFUND, AcctType.CARD, rx("""Transaction\s+Reversed!\s*On\s+HDFC\s+Bank\s+CREDIT\s+Card\s+[xX]*(?<acc>\d{4,})\s+Amt:\s*Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+By\s+(?<party>.+?)\s+On\s"""), tier = 10),
    )

    /** Returns null when the message isn't an explicit credit-card rule match. */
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

            val cur = if (g(m, "cur")?.uppercase()?.startsWith("USD") == true) "USD" else "INR"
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

        return null
    }
}
