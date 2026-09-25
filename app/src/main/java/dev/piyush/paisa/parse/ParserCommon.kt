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
    val generic: Boolean,
    // Transfer lifecycle. Appended with defaults so every existing positional
    // construction of Parsed keeps compiling.
    /** The UTR, normalised. The only key strong enough to pair two legs of a transfer. */
    val transferRef: String? = null,
    /** This message alone must not move a balance - the transfer can still fail. */
    val provisional: Boolean = false,
    /** Rule id this message completes, if it is a completion notice. */
    val confirms: String? = null,
    val transferOut: Boolean = false,
    val transferIn: Boolean = false,
    /** A wording variant the exact rules missed: park it, never guess a direction. */
    val quarantine: Boolean = false
)

internal val RO = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
internal fun rx(p: String) = Regex(p, RO)

internal class Rule(
    val id: String, val bank: String, val kind: Kind, val acct: AcctType,
    val pattern: Regex, val bal: Regex? = null, val avl: Regex? = null,
    val require: Regex? = null, val viaCard: Boolean = false,
    val fastag: Boolean = false, val noAmount: Boolean = false,
    val ref: Regex? = null, val provisional: Boolean = false,
    val confirms: String? = null, val transferOut: Boolean = false,
    val transferIn: Boolean = false, val quarantine: Boolean = false,
    /**
     * Match precedence, assigned by codegen from the tags above, never by hand:
     * 0 transfer lifecycle, 10 ordinary bank rule, 20 quarantine. The generated
     * list is emitted in this order. The generic fallback is not a rule at all -
     * it lives after the matching loop, so it is always last.
     */
    val tier: Int = 10
)

/** Which bank sent the message. Shared: both a bank-account and a card SMS need it. */
object BankSenders {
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
        "MYSBIC" to "SBICARD",
        "AXISBK" to "AXIS",
        "AXISBN" to "AXIS",
        "AXIS" to "AXIS",
        "IDFCTS" to "IDFC",
    )

    /** The banks this parser recognises, offered when adding an account by hand. */
    val knownBanks: List<String> = bankTags.map { it.second }.distinct().sorted()

    fun bankOf(sender: String?): String? {
        val s = (sender ?: "").uppercase()
        for ((tag, b) in bankTags) if (s.contains(tag)) return b
        return null
    }
}

internal val noise = listOf(
    """\bOTPs?\b""",
    """one[- ]time password""",
    """do not share""",
    """verification\s*code|security\s*code|authentication\s*code""",
    """valid\s+(for|till|until)\b|\bexpires?\s+(in|at|on)\b|will\s+expire""",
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
    """credited to Beneficiary""",
    """outstanding.{0,300}ignore if already paid""",
    """there is a credit balance of""",
).map { rx(it) }

internal val keepOverride = listOf(
    """having balance Rs""",
    """Statement is sent""",
    """Amt Due""",
).map { rx(it) }

internal val balAvl = rx("""Avl\.?\s*(?:Bal|bal|Balance)\.?\s*(?:in your A/c is\s*)?[:\s]*(?:INR|Rs)?\.?\s*(?<bal>-?\d[\d,]*(?:\.\d{1,2})?)""")
internal val balPlain = rx("""\bBal\.?[:\s]*(?:INR|Rs)?\.?\s*(?<bal>-?\d[\d,]*(?:\.\d{1,2})?)""")
internal val avlLimit = rx("""(?:Avl|Available)\.?\s*(?:Limit|Lmt|LIMIT)\s*(?:IS)?[:\s]*(?:INR|Rs)?\.?\s*(?<avl>-?\d[\d,]*(?:\.\d{1,2})?)""")
internal val refPat = rx("""(?:UTR(?:\s*Ref)?|Txn\s*No|Transaction\s*No|RRN)\.?\s*:?\s*(?<ref>[A-Za-z0-9]{3,}(?:[-/][A-Za-z0-9]{2,}){0,3})(?![A-Za-z0-9])""")
internal val gDebit = rx("""\b(debited|debit|spent|sent|withdrawn|paid|deducted|purchase|transferred)\b""")
internal val gCredit = rx("""\b(credited|credit(?!\s*card)|received|deposited|refund|reversal)\b""")
internal val gAmount = rx("""(?<cur>INR|Rs|(?<![A-Za-z])(?:USD|EUR|GBP|SGD|AUD|CAD|CHF|JPY|HKD|THB|MYR|NZD))\.?\s*(?<amt>\d[\d,]*(?:\.\d{1,2})?)""")
internal val gAccount = rx("""(?:A/[Cc]|AC|a/c|Acct|Account|Card|card)\s*(?:No\.?|ending(?:\s+with)?)?\s*[*xX#]{1,}\s*(?<acc>\d{4,})""")
internal val gCard = rx("""credit\s*card|BLOCK\s+CC""")
internal val gDebitCard = rx("""debit\s*card""")

/** "Rs", "Rs.", "INR" or nothing is rupees; anything else is the code as printed. */
internal fun currencyOf(token: String?): String {
    val t = token?.trim()?.trimEnd('.')?.uppercase() ?: return "INR"
    return if (t == "RS" || t == "INR" || t.isEmpty()) "INR" else t
}

internal fun num(s: String?): Double? =
    s?.replace(",", "")?.trim()?.toDoubleOrNull()

internal fun last4(s: String?): String? {
    if (s == null) return null
    val d = s.filter { it.isDigit() }
    return if (d.length >= 4) d.takeLast(4) else null
}

internal fun g(m: MatchResult, name: String): String? =
    try { (m.groups as? MatchNamedGroupCollection)?.get(name)?.value }
    catch (e: Exception) { null }

internal fun grab(r: Regex, text: String, name: String): Double? {
    val m = r.find(text) ?: return null
    return num(g(m, name))
}

internal fun grabStr(r: Regex, text: String, name: String): String? {
    val m = r.find(text) ?: return null
    return g(m, name)
}

/**
 * Folds a reference to one comparable form, so ABC-123, abc/123 and ABC123 are one
 * key. The length floor turns a junk capture into null, which sends the message to
 * review - a safe failure, where a wrong correlation would move money.
 */
internal fun normRef(s: String?): String? =
    s?.uppercase()?.filter { it.isLetterOrDigit() }?.takeIf { it.length >= 6 }

internal fun round2(v: Double) = kotlin.math.round(v * 100) / 100.0

/** Collapses whitespace and checks the noise filter. Null means: stop, this
 *  message isn't worth either parser's time (blank, unknown sender, or noise). */
internal fun preamble(sender: String?, body: String?): Pair<String, String>? {
    if (body.isNullOrBlank()) return null
    val bank = BankSenders.bankOf(sender) ?: return null
    val text = body.replace(Regex("""\s+"""), " ").trim()
    val keep = keepOverride.any { it.containsMatchIn(text) }
    if (!keep && noise.any { it.containsMatchIn(text) }) return null
    return bank to text
}
