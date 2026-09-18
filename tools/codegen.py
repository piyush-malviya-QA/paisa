"""Emits BankParser.kt and CardParser.kt from rules.py, so Python and Kotlin can
never disagree.

Bank-account parsing (debit/credit, a debit card or FASTag against the account)
and credit-card parsing (spend, payment, refund, statement) are two separate
Kotlin objects, each with its own rule list and its own matching loop, backed
by shared plumbing (sender -> bank lookup, noise filtering, the generic
fallback's regexes) in ParserCommon.kt.

CardParser is a pure rule matcher: it only ever answers with an explicit
CARD_RULES match and returns null otherwise - deliberately no fuzzy fallback
of its own. A generic heuristic keyed on incidental wording (say, "Credit
Card" turning up in a party name on what is really a bank-account rule, e.g.
"Paid Rs.2807 For: Credit Card payment From HDFC Bank A/c XX1111") must not
get a chance to answer before every explicit rule - bank or card - has had
one; the only way to guarantee that ordering is to keep the guess in a single
place. So BankParser carries the whole original fallback: after its own
BANK_RULES, it guesses DEBIT/CREDIT vs CARD_SPEND/CARD_PAYMENT from generic
wording, and only when that guess also fails does it return the
Kind.UNKNOWN/AcctType.NONE sentinel - unchanged from the single-engine parser
this replaced.

The ordering rule a caller needs: try CardParser first, then BankParser.
BankParser is the catch-all - for any message from a known bank that isn't
noise, it always returns a Parsed, so a real message is never silently
dropped as long as CardParser was given first refusal.
"""
import rules as R

def k(p):
    return p.replace('(?P<', '(?<')

def kstr(p):
    assert '"""' not in p and '$' not in p, p
    return '"""%s"""' % k(p)

common = []
bank = []
card = []

# ================================================================== common
cw = common.append
cw('''package dev.piyush.paisa.parse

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

internal val RO = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
internal fun rx(p: String) = Regex(p, RO)

internal class Rule(
    val id: String, val bank: String, val kind: Kind, val acct: AcctType,
    val pattern: Regex, val bal: Regex? = null, val avl: Regex? = null,
    val require: Regex? = null, val viaCard: Boolean = false,
    val fastag: Boolean = false, val noAmount: Boolean = false
)

/** Which bank sent the message. Shared: both a bank-account and a card SMS need it. */
object BankSenders {
    private val bankTags: List<Pair<String, String>> = listOf(''')
for tag, b in R.BANK_TAGS:
    cw('        "%s" to "%s",' % (tag, b))
cw('    )\n')
cw('    /** The banks this parser recognises, offered when adding an account by hand. */')
cw('    val knownBanks: List<String> = bankTags.map { it.second }.distinct().sorted()\n')
cw('''    fun bankOf(sender: String?): String? {
        val s = (sender ?: "").uppercase()
        for ((tag, b) in bankTags) if (s.contains(tag)) return b
        return null
    }
}
''')

cw('internal val noise = listOf(')
for p in R.NOISE:
    cw('    %s,' % kstr(p))
cw(').map { rx(it) }\n')

cw('internal val keepOverride = listOf(')
for p in R.KEEP_OVERRIDE:
    cw('    %s,' % kstr(p))
cw(').map { rx(it) }\n')

cw('internal val balAvl = rx(%s)' % kstr(R.BAL_AVL))
cw('internal val balPlain = rx(%s)' % kstr(R.BAL_PLAIN))
cw('internal val avlLimit = rx(%s)' % kstr(R.AVL_LIMIT))
cw('internal val gDebit = rx(%s)' % kstr(R.G_DEBIT))
cw('internal val gCredit = rx(%s)' % kstr(R.G_CREDIT))
cw('internal val gAmount = rx(%s)' % kstr(R.G_AMOUNT))
cw('internal val gAccount = rx(%s)' % kstr(R.G_ACCOUNT))
cw('internal val gCard = rx(%s)\n' % kstr(R.G_CARD_HINT))

cw(r'''internal fun num(s: String?): Double? =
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
''')

def emit_rule(w, rid, bnk, kind, acct, pat, ex):
    parts = ['"%s"' % rid, '"%s"' % bnk, 'Kind.%s' % kind, 'AcctType.%s' % acct,
             'rx(%s)' % kstr(pat)]
    if 'bal' in ex:
        parts.append('bal = %s' % ('balAvl' if ex['bal'] is R.BAL_AVL else 'balPlain'))
    if 'avl' in ex: parts.append('avl = avlLimit')
    if 'require' in ex: parts.append('require = rx(%s)' % kstr(ex['require']))
    if ex.get('via_card'): parts.append('viaCard = true')
    if ex.get('fastag'): parts.append('fastag = true')
    if ex.get('no_amount'): parts.append('noAmount = true')
    w('        Rule(%s),' % ', '.join(parts))

def emit_match(w):
    w(r'''            val amount = if (r.noAmount) null else num(g(m, "amt"))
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
                party, r.viaCard, round2(conf), false)''')

# ================================================================== BankParser
bw = bank.append
bw('''package dev.piyush.paisa.parse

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

    private val rules: List<Rule> = listOf(''')
for rid, bnk, kind, acct, pat, ex in R.BANK_RULES:
    emit_rule(bw, rid, bnk, kind, acct, pat, ex)
bw('    )\n')

bw(r'''    /** Returns null when the message is not from a bank, or is pure noise. */
    fun parse(sender: String?, body: String?): Parsed? {
        val (bank, text) = preamble(sender, body) ?: return null

        for (r in rules) {
            if (r.bank != bank) continue
            if (r.require != null && !r.require.containsMatchIn(text)) continue
            val m = r.pattern.find(text) ?: continue
''')
emit_match(bw)
bw(r'''        }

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
}
''')

# ================================================================== CardParser
kw = card.append
kw('''package dev.piyush.paisa.parse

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

    private val rules: List<Rule> = listOf(''')
for rid, bnk, kind, acct, pat, ex in R.CARD_RULES:
    emit_rule(kw, rid, bnk, kind, acct, pat, ex)
kw('    )\n')

kw(r'''    /** Returns null when the message isn't an explicit credit-card rule match. */
    fun parse(sender: String?, body: String?): Parsed? {
        val (bank, text) = preamble(sender, body) ?: return null

        for (r in rules) {
            if (r.bank != bank) continue
            if (r.require != null && !r.require.containsMatchIn(text)) continue
            val m = r.pattern.find(text) ?: continue
''')
emit_match(kw)
kw(r'''        }

        return null
    }
}
''')

# ================================================================== write + verify
def write(path, parts):
    src = '\n'.join(parts)
    assert src.count('{') == src.count('}'), '%s: unbalanced braces' % path
    open(path, 'w').write(src)
    return src

write('ParserCommon.kt', common)
write('BankParser.kt', bank)
write('CardParser.kt', card)
print('generated ParserCommon.kt, BankParser.kt, CardParser.kt, braces balanced')
