"""Emits Parser.kt from rules.py so Python and Kotlin can never disagree."""
import rules as R

def k(p):
    return p.replace('(?P<', '(?<')

def kstr(p):
    assert '"""' not in p and '$' not in p, p
    return '"""%s"""' % k(p)

out = []
w = out.append

# ---------------------------------------------------------------- header
w('''package dev.piyush.paisa.parse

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
''')

# ---------------------------------------------------------------- data
w('    private val bankTags: List<Pair<String, String>> = listOf(')
for tag, b in R.BANK_TAGS:
    w('        "%s" to "%s",' % (tag, b))
w('    )\n')

w('    /** The banks this parser recognises, offered when adding an account by hand. */')
w('    val knownBanks: List<String> = bankTags.map { it.second }.distinct().sorted()\n')

w('''    fun bankOf(sender: String?): String? {
        val s = (sender ?: "").uppercase()
        for ((tag, b) in bankTags) if (s.contains(tag)) return b
        return null
    }
''')

w('    private val noise = listOf(')
for p in R.NOISE:
    w('        %s,' % kstr(p))
w('    ).map { rx(it) }\n')

w('    private val keepOverride = listOf(')
for p in R.KEEP_OVERRIDE:
    w('        %s,' % kstr(p))
w('    ).map { rx(it) }\n')

w('    private val balAvl = rx(%s)' % kstr(R.BAL_AVL))
w('    private val balPlain = rx(%s)' % kstr(R.BAL_PLAIN))
w('    private val avlLimit = rx(%s)' % kstr(R.AVL_LIMIT))
w('    private val gDebit = rx(%s)' % kstr(R.G_DEBIT))
w('    private val gCredit = rx(%s)' % kstr(R.G_CREDIT))
w('    private val gAmount = rx(%s)' % kstr(R.G_AMOUNT))
w('    private val gAccount = rx(%s)' % kstr(R.G_ACCOUNT))
w('    private val gCard = rx(%s)\n' % kstr(R.G_CARD_HINT))

w('    private val rules: List<Rule> = listOf(')
for rid, bank, kind, acct, pat, ex in R.RULES:
    parts = ['"%s"' % rid, '"%s"' % bank, 'Kind.%s' % kind, 'AcctType.%s' % acct,
             'rx(%s)' % kstr(pat)]
    if 'bal' in ex:
        parts.append('bal = %s' % ('balAvl' if ex['bal'] is R.BAL_AVL else 'balPlain'))
    if 'avl' in ex: parts.append('avl = avlLimit')
    if 'require' in ex: parts.append('require = rx(%s)' % kstr(ex['require']))
    if ex.get('via_card'): parts.append('viaCard = true')
    if ex.get('fastag'): parts.append('fastag = true')
    if ex.get('no_amount'): parts.append('noAmount = true')
    w('        Rule(%s),' % ', '.join(parts))
w('    )\n')

# ---------------------------------------------------------------- engine
w(r'''    private fun num(s: String?): Double? =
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
''')

# ---------------------------------------------------------------- balance reply
w('    private val otpGuard = rx(%s)' % kstr(R.OTP_GUARD))
w('    private val strongKeys = rx(%s)' % kstr(R.BAL_STRONG_KEYS))
w('    private val anyKey = rx(%s)' % kstr(R.BAL_ANY_KEY))
w('    private val curNum = rx(%s)' % kstr(R.BAL_CUR_NUM))
w('    private val bareNum = rx(%s)\n' % kstr(R.BAL_BARE_NUM))

w(r'''    /**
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
''')

open('Parser.kt', 'w').write('\n'.join(out))
src = '\n'.join(out)
assert src.count('{') == src.count('}'), 'unbalanced braces'
assert src.count('fun balanceFromReply') == 1
print('generated, braces balanced, one balanceFromReply')
