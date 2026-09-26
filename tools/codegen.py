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

def validate(all_rules):
    """Fails the build on a mistake that would otherwise be silent and permanent.

    A typo in 'confirms' does not throw at runtime - it parks every transfer of that
    kind in review forever, and nobody finds out until a balance is wrong."""
    ids = [r[0] for r in all_rules]
    dupes = {i for i in ids if ids.count(i) > 1}
    assert not dupes, 'duplicate rule ids: %s' % sorted(dupes)

    by_id = {r[0]: r for r in all_rules}
    provisional = {r[0] for r in all_rules if r[5].get('provisional')}
    confirmed = set()

    for rid, bnk, kind, acct, pat, ex in all_rules:
        target = ex.get('confirms')
        if target:
            assert target in by_id, '%s confirms unknown rule %s' % (rid, target)
            assert target in provisional, '%s confirms %s, which is not provisional' % (rid, target)
            assert not ex.get('provisional'), '%s is both provisional and a confirmation' % rid
            confirmed.add(target)
        if ex.get('transfer_out'):
            # Also what keeps a reversal out of the outgoing set: a reversal is money
            # coming back, i.e. a CREDIT, and the guard that blocks a second outgoing
            # leg for one UTR would otherwise reject it.
            assert kind == 'DEBIT', 'transfer_out rule %s must be a DEBIT, got %s' % (rid, kind)
        if ex.get('transfer_in'):
            assert kind == 'CREDIT', 'transfer_in rule %s must be a CREDIT, got %s' % (rid, kind)
        if ex.get('quarantine'):
            assert '(?P<acc>' not in pat, 'quarantine rule %s must not capture an account' % rid

    # A provisional rule nothing can confirm parks every such transfer permanently.
    # At least one, not exactly one: a bank may word its completion notice two ways.
    orphans = provisional - confirmed
    assert not orphans, 'provisional rules with no confirmation rule: %s' % sorted(orphans)

    # A bank that can confirm must also have a net for a reworded confirmation,
    # or the variant falls through to the generic fallback and becomes a credit.
    confirm_banks = {r[1] for r in all_rules if r[5].get('confirms')}
    quarantine_banks = {r[1] for r in all_rules if r[5].get('quarantine')}
    missing = confirm_banks - quarantine_banks
    assert not missing, 'banks with a confirmation rule but no quarantine rule: %s' % sorted(missing)


def by_tier(rules):
    """Stable sort, so precedence comes from the tags rather than from where in the
    file someone happened to paste a rule."""
    return sorted(rules, key=lambda r: tier_of(r[5]))


def k(p):
    return p.replace('(?P<', '(?<')

def kstr(p):
    assert '"""' not in p and '$' not in p, p
    return '"""%s"""' % k(p)

validate(list(R.BANK_RULES) + list(R.CARD_RULES))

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
cw('internal val refPat = rx(%s)' % kstr(R.REF))
cw('internal val gDebit = rx(%s)' % kstr(R.G_DEBIT))
cw('internal val gCredit = rx(%s)' % kstr(R.G_CREDIT))
cw('internal val gAmount = rx(%s)' % kstr(R.G_AMOUNT))
cw('internal val gAccount = rx(%s)' % kstr(R.G_ACCOUNT))
cw('internal val gCard = rx(%s)' % kstr(R.G_CARD_HINT))
cw('internal val gDebitCard = rx(%s)\n' % kstr(R.G_DEBIT_CARD_HINT))

cw(r'''/** "Rs", "Rs.", "INR" or nothing is rupees; anything else is the code as printed. */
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
''')

def tier_of(ex):
    """Precedence from the rule's own tags, so an author can never mis-set it.

    A specific transfer rule must beat a broad ordinary one: a loose bank CREDIT rule
    sitting above a completion notice would match it first and invent a credit, and the
    quarantine net behind it would never be reached."""
    if ex.get('quarantine'):
        return 20
    if ex.get('provisional') or ex.get('confirms') or ex.get('transfer_out') or ex.get('transfer_in'):
        return 0
    return 10


def wants_ref(ex):
    return bool(ex.get('confirms') or ex.get('transfer_out') or ex.get('transfer_in'))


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
    if ex.get('ref'): parts.append('ref = rx(%s)' % kstr(ex['ref']))
    if ex.get('provisional'): parts.append('provisional = true')
    if ex.get('confirms'): parts.append('confirms = "%s"' % ex['confirms'])
    if ex.get('transfer_out'): parts.append('transferOut = true')
    if ex.get('transfer_in'): parts.append('transferIn = true')
    if ex.get('quarantine'): parts.append('quarantine = true')
    parts.append('tier = %d' % tier_of(ex))
    w('        Rule(%s),' % ', '.join(parts))

def emit_match(w):
    w(r'''            val amount = if (r.noAmount) null else num(g(m, "amt"))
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
                quarantine = r.quarantine)''')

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
for rid, bnk, kind, acct, pat, ex in by_tier(R.BANK_RULES):
    emit_rule(bw, rid, bnk, kind, acct, pat, ex)
bw('    )\n')

bw('''    /**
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
''')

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
for rid, bnk, kind, acct, pat, ex in by_tier(R.CARD_RULES):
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
print('rules validated: %d bank, %d card' % (len(R.BANK_RULES), len(R.CARD_RULES)))
