package dev.piyush.paisa.parse

// GENERATED FILE. Source of truth: tools/rules.py
// Regenerate with:  python3 tools/codegen.py

enum class Kind { DEBIT, CREDIT, CARD_SPEND, CARD_PAYMENT, CARD_REFUND, CARD_STATEMENT, BALANCE, UNKNOWN }
enum class AcctType { BANK, CARD, FASTAG, NONE }

data class Parsed(
    val ruleId: String?,
    val bank: String,
    val kind: Kind,
    val acctType: AcctType,
    val last4: String?,
    val amount: Double?,
    val currency: String,
    val statedBalance: Double?,
    val availableLimit: Double?,
    val party: String?,
    val viaCard: Boolean,
    val confidence: Double,
    val generic: Boolean
)

private val RO = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
private fun rx(p: String) = Regex(p, RO)

private class Rule(
    val id: String, val bank: String, val kind: Kind, val acct: AcctType,
    val pattern: Regex, val bal: Regex? = null, val avl: Regex? = null,
    val require: Regex? = null, val viaCard: Boolean = false,
    val fastag: Boolean = false, val noAmount: Boolean = false
)

object Parser {

    private val bankTags: List<Pair<String, String>> = listOf(
        "HDFCBK" to "HDFC",
        "HDFCBN" to "HDFC",
        "HDFCBA" to "HDFC",
        "HDFCSL" to "HDFC",
        "KOTAKB" to "KOTAK",
        "KOTAKM" to "KOTAK",
        "KOTAK" to "KOTAK",
        "ICICIT" to "ICICI",
        "ICICIB" to "ICICI",
        "ICICIN" to "ICICI",
        "ICICI" to "ICICI",
        "UCOBNK" to "UCO",
        "UCOBK" to "UCO",
        "SBIINB" to "SBI",
        "SBIUPI" to "SBI",
        "CBSSBI" to "SBI",
        "ATMSBI" to "SBI",
        "SBIPSG" to "SBI",
        "SBIBNK" to "SBI",
        "SBICRD" to "SBICARD",
        "AXISBK" to "AXIS",
        "AXISBN" to "AXIS",
        "AXIS" to "AXIS",
    )

    /** The banks this parser recognises, offered when adding an account by hand. */
    val knownBanks: List<String> = bankTags.map { it.second }.distinct().sorted()

    fun bankOf(sender: String?): String? {
        val s = (sender ?: "").uppercase()
        for ((tag, b) in bankTags) if (s.contains(tag)) return b
        return null
    }

    private val noise = listOf(
        """\bOTP\b""",
        """one[- ]time password""",
        """do not share""",
        """pre-?approved""",
        """\boffer\b""",
        """\beligible\b""",
        """click here""",
        """loan (facility|amount|appl)""",
        """personal loan""",
        """smartemi""",
        """lounge access""",
        """scheduled maintenance""",
        """foundation day""",
        """autopay mandate""",
        """standing instructions""",
        """\bcashback offer""",
        """know more""",
        """download.{0,20}app""",
        """\bwill be (deducted|debited)\b""",
        """thank you for calling""",
        """periodic updation""",
        """not registered""",
        """is due by|pay total due|kindly pay total due|amt due""",
        """\bstatement is sent\b""",
        """declined|failed due to|unsuccessful|insufficient""",
        """login alert|kyc record|survey|foreclosed|payee|card controls""",
        """registration for your|link request|limit modification""",
        """converted into EMI|EMI due on""",
        """mobile app|share your experience|login pin""",
        """email id|bounced|RELEASE_AMOUNT""",
        """successfully added your""",
        """reward points|UPI-Mandate|Mandate Cancelled|has requested Rs|cheques deposited""",
        """new hdfc bank app|increased limit|deactivated if|features and charges""",
        """Loan Acc .* closed|IT Refund""",
        """value your relationship|part payment clause|interaction experience""",
        """received today for processing|ASBA application""",
    ).map { rx(it) }

    private val keepOverride = listOf(
        """having balance Rs""",
        """Statement is sent""",
        """Amt Due""",
    ).map { rx(it) }

    private val balAvl = rx("""Avl\.?\s*(?:Bal|bal|Balance)\.?\s*(?:in your A/c is\s*)?[:\s]*(?:INR|Rs)?\.?\s*(?<bal>-?\d[\d,]*(?:\.\d{1,2})?)""")
    private val balPlain = rx("""\bBal\.?[:\s]*(?:INR|Rs)?\.?\s*(?<bal>-?\d[\d,]*(?:\.\d{1,2})?)""")
    private val avlLimit = rx("""(?:Avl|Available)\.?\s*(?:Limit|Lmt|LIMIT)\s*(?:IS)?[:\s]*(?:INR|Rs)?\.?\s*(?<avl>-?\d[\d,]*(?:\.\d{1,2})?)""")
    private val gDebit = rx("""\b(debited|debit|spent|sent|withdrawn|paid|deducted|purchase|transferred)\b""")
    private val gCredit = rx("""\b(credited|credit|received|deposited|refund|reversal)\b""")
    private val gAmount = rx("""(?:INR|Rs|USD)\.?\s*(?<amt>\d[\d,]*(?:\.\d{1,2})?)""")
    private val gAccount = rx("""(?:A/[Cc]|AC|a/c|Acct|Account|Card|card)\s*(?:No\.?|ending(?:\s+with)?)?\s*[*xX#]{1,}\s*(?<acc>\d{4,})""")
    private val gCard = rx("""credit\s*card|BLOCK\s+CC""")

    private val rules: List<Rule> = listOf(
        Rule("HDFC_UPI_OUT", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""Sent\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+From\s+HDFC\s+Bank\s+A/C\s+[*xX]*(?<acc>\d{4,})\s+To\s+(?<party>.+?)\s+On\s+\d""")),
        Rule("HDFC_MANDATE_DR", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""UPI\s+Mandate:\s*Sent\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+from\s+HDFC\s+Bank\s+A/c\s+[*xX]*(?<acc>\d{4,})\s+To\s+(?<party>.+?)\s+\d""")),
        Rule("HDFC_CREDIT_ALERT", "HDFC", Kind.CREDIT, AcctType.BANK, rx("""Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+credited\s+to\s+HDFC\s+Bank\s+A/c\s+[xX]*(?<acc>\d{4,})(?:.*?from\s+VPA\s+(?<party>\S+))?""")),
        Rule("HDFC_DEPOSIT", "HDFC", Kind.CREDIT, AcctType.BANK, rx("""INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+(?:deposited\s+in|in)\s+HDFC\s+Bank\s+A/c\s+[xX]*(?<acc>\d{4,})"""), bal = balAvl),
        Rule("HDFC_DEBIT_UPD", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+debited\s+from\s+HDFC\s+Bank\s+(?:A/c\s+)?[xX]*(?<acc>\d{4,})"""), bal = balAvl),
        Rule("HDFC_NACH_DR", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+deducted\s+from\s+HDFC\s+Bank\s+A/C\s+No\.?\s*[xX]*(?<acc>\d{4,})\s+towards\s+(?<party>.+?)\s+UMRN""")),
        Rule("HDFC_OB_DR", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""Amt\s+Deducted!\s*Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+from\s+your\s+HDFC\s+Bank\s+A/c\s+[xX]*(?<acc>\d{4,})\s+for\s+(?<party>.+?)\s+via""")),
        Rule("HDFC_OB_PAY", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""Paid\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+For:\s*(?<party>.+?)\s+From\s+HDFC\s+Bank\s+A/c\s+[xX]*(?<acc>\d{4,})""")),
        Rule("HDFC_DC_ATM", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+withdrawn\s+from\s+HDFC\s+Bank\s+Card\s+[xX]*(?<acc>\d{4,})\s+at\s+(?<party>.+?)\s+on\s"""), bal = balAvl, viaCard = true),
        Rule("HDFC_DC_ATM2", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""Withdrawn\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+From\s+HDFC\s+Bank\s+Card\s+[xX]*(?<acc>\d{4,})\s+At\s+(?<party>.+?)\s+On\s"""), bal = balPlain, require = rx("""BLOCK\s+DC"""), viaCard = true),
        Rule("HDFC_DC_SPEND", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""Spent\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+(?:On|From)\s+HDFC\s+Bank\s+Card\s+[xX]*(?<acc>\d{4,})\s+At\s+(?<party>.+?)\s+On\s"""), bal = balPlain, require = rx("""BLOCK\s+DC"""), viaCard = true),
        Rule("HDFC_DC_SPEND2", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+spent\s+on\s+HDFC\s+Bank\s+Card\s+[xX]*(?<acc>\d{4,})\s+at\s+(?<party>.+?)\s+on\s"""), bal = balPlain, require = rx("""BLOCK\s+DC"""), viaCard = true),
        Rule("HDFC_CC_SPEND", "HDFC", Kind.CARD_SPEND, AcctType.CARD, rx("""Spent\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+(?:On|From)\s+HDFC\s+Bank\s+Card\s+[xX]*(?<acc>\d{4,})\s+At\s+(?<party>.+?)\s+On\s"""), require = rx("""BLOCK\s+CC""")),
        Rule("HDFC_CC_SPEND2", "HDFC", Kind.CARD_SPEND, AcctType.CARD, rx("""Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+spent\s+on\s+HDFC\s+Bank\s+Card\s+[xX]*(?<acc>\d{4,})\s+at\s+(?<party>.+?)\s+on\s"""), require = rx("""BLOCK\s+CC""")),
        Rule("HDFC_CC_PAY1", "HDFC", Kind.CARD_PAYMENT, AcctType.CARD, rx("""PAYMENT\s+OF\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+RECEIVED\s+TOWARDS\s+YOUR\s+CREDIT\s+CARD\s+ENDING\s+WITH\s+(?<acc>\d{4,})"""), avl = avlLimit),
        Rule("HDFC_CC_PAY2", "HDFC", Kind.CARD_PAYMENT, AcctType.CARD, rx("""Payment\s+of\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+was\s+credited\s+to\s+your\s+card\s+ending\s+(?<acc>\d{4,})""")),
        Rule("HDFC_CC_PAY3", "HDFC", Kind.CARD_PAYMENT, AcctType.CARD, rx("""Online\s+Payment\s+of\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+vide\s+Ref#\s*\S+\s+was\s+credited\s+to\s+your\s+card\s+ending\s+(?<acc>\d{4,})""")),
        Rule("HDFC_CC_DUE", "HDFC", Kind.CARD_STATEMENT, AcctType.CARD, rx("""Amt\s+Due:\s*Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+on\s+HDFC\s+Bank\s+Credit\s+Card\s+[xX]*(?<acc>\d{4,})""")),
        Rule("HDFC_CC_STMT", "HDFC", Kind.CARD_STATEMENT, AcctType.CARD, rx("""HDFC\s+Bank\s+Credit\s+Card\s+[xX]*(?<acc>\d{4,})\s+Statement:\s*Total\s+due(?:\s+amt)?:\s*Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)""")),
        Rule("KOTAK_UPI_OUT", "KOTAK", Kind.DEBIT, AcctType.BANK, rx("""Sent\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+from\s+Kotak\s+Bank\s+A/?[Cc]\s+[xX]*(?<acc>\d{4,})\s+to\s+(?<party>.+?)\s+on\s""")),
        Rule("KOTAK_UPI_IN", "KOTAK", Kind.CREDIT, AcctType.BANK, rx("""Received\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+in\s+your\s+Kotak\s+Bank\s+A/?[Cc]\s+[xX]*(?<acc>\d{4,})\s+from\s+(?<party>.+?)\s+on\s""")),
        Rule("KOTAK_NACH_IN", "KOTAK", Kind.CREDIT, AcctType.BANK, rx("""INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+is\s+credited\s+to\s+your\s+Account\s+[xX]*(?<acc>\d{4,})\s+on\s+\S+\s+towards\s+(?<party>.+?)\s+Kotak""")),
        Rule("KOTAK_NEFT_IN", "KOTAK", Kind.CREDIT, AcctType.BANK, rx("""Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+credited\s+to\s+your\s+Kotak\s+Bank\s+a/c\s+[xX]*(?<acc>\d{4,})\s+via\s+(?<party>\S+)""")),
        Rule("KOTAK_EMI_DR", "KOTAK", Kind.DEBIT, AcctType.BANK, rx("""INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+is\s+debited\s+from\s+Kotak\s+Bank\s+A/c\s+[xX]*(?<acc>\d{4,})\s+towards\s+(?<party>.{1,60})""")),
        Rule("KOTAK_EMI_DR2", "KOTAK", Kind.DEBIT, AcctType.BANK, rx("""Amount\s+of\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+has\s+been\s+debited\s+from\s+your\s+Kotak\s+bank\s+account\s+[xX]*(?<acc>\d{4,})\s+on\s+\S+\s+towards\s+(?<party>.{1,60})""")),
        Rule("KOTAK_PG_DR", "KOTAK", Kind.DEBIT, AcctType.BANK, rx("""Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+debited\s+from\s+A/C\s+[xX]*(?<acc>\d{4,})\s+via\s+Kotak\s+Bank\s+(?<party>PG)""")),
        Rule("KOTAK_DC_SPEND", "KOTAK", Kind.DEBIT, AcctType.BANK, rx("""Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+spent\s+(?:on|using)\s+Kotak\s+Bank\s+Debit\s+Card\s+[xX]*(?<acc>\d{4,})\s+(?:at|on)\s+(?<party>.+?)\s+on\s"""), bal = balAvl, viaCard = true),
        Rule("UCO_DR", "UCO", Kind.DEBIT, AcctType.BANK, rx("""A/c\s+[xX]*(?<acc>\d{4,})\s+Debited\s+with\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)"""), bal = balAvl),
        Rule("UCO_CR", "UCO", Kind.CREDIT, AcctType.BANK, rx("""A/c\s+[xX]*(?<acc>\d{4,})\s+Credited\s+with\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)"""), bal = balAvl),
        Rule("UCO_DR2", "UCO", Kind.DEBIT, AcctType.BANK, rx("""UCO\s+Bank\s+[Aa]/c\s+[xX]*(?<acc>\d{4,})\s+(?:has\s+been\s+Debited\s+with|is\s+debited\s+with)\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)"""), bal = balAvl),
        Rule("UCO_CR2", "UCO", Kind.CREDIT, AcctType.BANK, rx("""UCO\s+Bank\s+[Aa]/c\s+[xX]*(?<acc>\d{4,})\s+(?:has\s+been\s+Credited\s+with|is\s+credited\s+with)\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)"""), bal = balAvl),
        Rule("UCO_BAL", "UCO", Kind.BALANCE, AcctType.BANK, rx("""A/c\s+[\dxX]*(?<acc>\d{4,})\s+having\s+balance\s+Rs\.?\s*\.?(?<bal>-?\d[\d,]*(?:\.\d{1,2})?)"""), noAmount = true),
        Rule("SBI_UPI_DR", "SBI", Kind.DEBIT, AcctType.BANK, rx("""A/C\s+[xX]*(?<acc>\d{4,})\s+debited\s+by\s+(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+on\s+date\s+\S+\s+trf\s+to\s+(?<party>.+?)\s+Refno""")),
        Rule("SBI_UPI_CR", "SBI", Kind.CREDIT, AcctType.BANK, rx("""A/C\s+[xX]*(?<acc>\d{4,})\s+credited\s+by\s+(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+on\s+date\s+\S+""")),
        Rule("SBI_DR", "SBI", Kind.DEBIT, AcctType.BANK, rx("""A/?C\s+[xX]*(?<acc>\d{4,})\s+Debited\s+INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)"""), bal = balAvl),
        Rule("SBI_CR", "SBI", Kind.CREDIT, AcctType.BANK, rx("""A/?C\s+[xX]*(?<acc>\d{4,})\s+Credited\s+INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)"""), bal = balAvl),
        Rule("ICICI_CC_SPEND1", "ICICI", Kind.CARD_SPEND, AcctType.CARD, rx("""(?<cur>INR|USD|Rs\.?)\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+spent\s+using\s+ICICI\s+Bank\s+Card\s+[xX]*(?<acc>\d{4,})\s+on\s+\S+\s+on\s+(?<party>.+?)\."""), avl = avlLimit),
        Rule("ICICI_CC_SPEND2", "ICICI", Kind.CARD_SPEND, AcctType.CARD, rx("""(?<cur>INR|USD|Rs\.?)\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+spent\s+on\s+ICICI\s+Bank\s+Card\s+[xX]*(?<acc>\d{4,})\s+on\s+\S+\s+at\s+(?<party>.+?)\."""), avl = avlLimit),
        Rule("ICICI_CC_PAY", "ICICI", Kind.CARD_PAYMENT, AcctType.CARD, rx("""Payment\s+of\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+has\s+been\s+received\s+on\s+your\s+ICICI\s+Bank\s+Credit\s+Card\s+[xX]*(?<acc>\d{4,})""")),
        Rule("ICICI_CC_REFUND", "ICICI", Kind.CARD_REFUND, AcctType.CARD, rx("""(?:Reversal\s+of\s+)?Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+(?:cashback\s+)?credited\s+to\s+ICICI\s+Bank\s+Credit\s+Card\s+[xX]*(?<acc>\d{4,})""")),
        Rule("ICICI_CC_STMT", "ICICI", Kind.CARD_STATEMENT, AcctType.CARD, rx("""ICICI\s+Bank\s+Credit\s+Card\s+[xX]*(?<acc>\d{4,})\s+Statement.*?Total\s+of\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)""")),
        Rule("ICICI_DR", "ICICI", Kind.DEBIT, AcctType.BANK, rx("""(?:Acct|A/c|Account)\s+[xX]*(?<acc>\d{4,})\s+debited\s+(?:with|for)\s+(?:INR|Rs)\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)"""), bal = balAvl),
        Rule("ICICI_CR", "ICICI", Kind.CREDIT, AcctType.BANK, rx("""(?:Acct|A/c|Account)\s+[xX]*(?<acc>\d{4,})\s+credited\s+with\s+(?:INR|Rs)\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)"""), bal = balAvl),
        Rule("ICICI_FASTAG", "ICICI", Kind.DEBIT, AcctType.FASTAG, rx("""Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+paid\s+at\s+(?<party>.+?)\s+for\s+\w+\s+on\s.*?ICICI\s+Bank\s+FASTag"""), bal = balPlain, fastag = true),
        Rule("ICICI_CC_REVERSED", "ICICI", Kind.CARD_REFUND, AcctType.CARD, rx("""transaction\s+of\s+(?<cur>INR|USD|Rs\.?)\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+on\s+ICICI\s+Bank\s+Credit\s+Card\s+[xX]*(?<acc>\d{4,})\s+at\s+(?<party>.+?)\s+dated.*?has\s+been\s+reversed"""), avl = avlLimit),
        Rule("HDFC_CC_REVERSED", "HDFC", Kind.CARD_REFUND, AcctType.CARD, rx("""Transaction\s+Reversed!\s*On\s+HDFC\s+Bank\s+CREDIT\s+Card\s+[xX]*(?<acc>\d{4,})\s+Amt:\s*Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+By\s+(?<party>.+?)\s+On\s""")),
        Rule("KOTAK_DC_SPEND2", "KOTAK", Kind.DEBIT, AcctType.BANK, rx("""You've\s+spent\s+Rs\.?\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+thru\s+Kotak\s+Bank\s+Debit\s+Card\s+[xX]*(?<acc>\d{4,})\s+at\s+(?<party>.+?)\s+on\s"""), bal = balAvl, viaCard = true),
        Rule("HDFC_CHQ_DR", "HDFC", Kind.DEBIT, AcctType.BANK, rx("""Received\s+Chq#\s*\S+\s+of\s+INR\s*(?<amt>-?\d[\d,]*(?:\.\d{1,2})?)\s+for\s+payment.*?Paid\s+from\s+your\s+HDFC\s+Bank\s+A/c\s+[xX]*(?<acc>\d{4,})"""), bal = balAvl),
    )

    private fun num(s: String?): Double? =
        s?.replace(",", "")?.trim()?.toDoubleOrNull()

    private fun last4(s: String?): String? {
        if (s == null) return null
        val d = s.filter { it.isDigit() }
        return if (d.length >= 4) d.takeLast(4) else null
    }

    private fun g(m: MatchResult, name: String): String? =
        try { (m.groups as? MatchNamedGroupCollection)?.get(name)?.value }
        catch (e: Exception) { null }

    private fun grab(r: Regex, text: String, name: String): Double? {
        val m = r.find(text) ?: return null
        return num(g(m, name))
    }

    private fun round2(v: Double) = kotlin.math.round(v * 100) / 100.0

    /** Returns null when the message is not from a bank, or is pure noise. */
    fun parse(sender: String?, body: String?): Parsed? {
        if (body.isNullOrBlank()) return null
        val bank = bankOf(sender) ?: return null
        val text = body.replace(Regex("""\s+"""), " ").trim()

        val keep = keepOverride.any { it.containsMatchIn(text) }
        if (!keep && noise.any { it.containsMatchIn(text) }) return null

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

            return Parsed(r.id, bank, r.kind, r.acct, acc4, amount, cur, stated, avl,
                party, r.viaCard, round2(conf), false)
        }

        // Generic fallback. Keeps the app working when a bank changes its wording.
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
                val stated = grab(balAvl, text, "bal") ?: grab(balPlain, text, "bal")
                return Parsed("GENERIC", bank, kind,
                    if (isCard) AcctType.CARD else AcctType.BANK,
                    acc4, num(g(am, "amt")), "INR", stated,
                    grab(avlLimit, text, "avl"), null, false,
                    if (acc4 != null) 0.7 else 0.45, true)
            }
        }

        return Parsed(null, bank, Kind.UNKNOWN, AcctType.NONE, null, null, "INR",
            null, null, null, false, 0.0, false)
    }

    private val otpGuard = rx("""\bOTP\b|do not share""")
    private val strongKeys = rx("""(avl\.?\s*bal|available\s*bal|closing\s*bal|current\s*bal|clear\s*bal|total\s*bal|a/?c\s*bal)""")
    private val anyKey = rx("""\bbal(?:ance)?\b""")
    private val curNum = rx("""(?:INR|Rs)\.?\s*(?<bal>-?\d[\d,]*(?:\.\d{1,2})?)""")
    private val bareNum = rx("""(?<![xX*\d])(?<bal>-?\d[\d,]*\.\d{1,2})""")

    /**
     * Pulls a balance out of a bank's reply to a balance enquiry.
     *
     * It finds the balance word first, then looks forward for the number. An earlier
     * version used one regex with a short gap, so a real Kotak reply like
     * "Available Balance in your Kotak Bank Account XXXXXX2222 is Rs.4,120.50"
     * fell outside the gap and returned nothing.
     */
    fun balanceFromReply(body: String?): Double? {
        if (body.isNullOrBlank()) return null
        val text = body.replace(Regex("""\s+"""), " ").trim()
        if (otpGuard.containsMatchIn(text)) return null

        val starts = ArrayList<Int>()
        strongKeys.findAll(text).forEach { starts.add(it.range.first) }
        if (starts.isEmpty()) anyKey.findAll(text).forEach { starts.add(it.range.first) }

        for (p in starts) {
            val window = text.substring(p, minOf(text.length, p + 140))
            curNum.find(window)?.let { return num(g(it, "bal")) }
            bareNum.find(window)?.let { return num(g(it, "bal")) }
        }
        return null
    }
}
