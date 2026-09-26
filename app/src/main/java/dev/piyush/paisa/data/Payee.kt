package dev.piyush.paisa.data

import java.util.Locale

/**
 * Who the money went to, or came from.
 *
 * A bank writes the same shop three different ways. "SWIGGY", "Swiggy Ltd" and
 * "PAYTM*SWIGGY 88421" are one payee to a person and three payees to a computer.
 * This turns any of them into one [Payee] with a stable [Payee.key], so totals
 * can be added up without spending categories.
 *
 * It also recovers a payee the parser never captured. Only 27 of the 48 rules
 * across BankParser.kt and CardParser.kt have a (?<party>) group, so UCO, SBI
 * credits and plain ICICI bank rows arrive with party = null. The full message
 * is always stored in Txn.body, so the name can still be read out of it later.
 * Nothing here writes to the database: the schema is left alone and the
 * recovery runs at read time.
 */

enum class PayeeKind {
    /** A UPI handle or a phone number. Money sent to a human. */
    PERSON,

    /** A shop, a biller, a mandate. Money paid for something. */
    MERCHANT
}

data class Payee(val key: String, val name: String, val kind: PayeeKind)

object Payees {

    /** Payment gateways sit in front of the real shop name. Drop them. */
    private val AGGREGATORS = setOf(
        "paytm", "payu", "raz", "razorpay", "razorpay1", "billdesk", "ccavenue",
        "cashfree", "easebuzz", "instamojo", "atom", "pine", "pinelabs", "bharatpe"
    )

    /** Company suffixes carry no identity. "Swiggy Ltd" and "Swiggy" are one shop. */
    private val SUFFIXES = setOf(
        "ltd", "limited", "pvt", "private", "llp", "inc", "corp", "co"
    )

    /** A cleaned name that is really a fragment of bank wording, not a payee. */
    private val BLOCKED = setOf(
        "", "ac", "acc", "acct", "account", "card", "upi", "bal", "balance",
        "avl", "ref", "refno", "txn", "otp", "na", "null", "info", "rs", "inr",
        "amount", "amt", "credit", "debit", "payment", "transaction"
    )

    /** VPA handles that belong to a shop even though they read like a person. */
    private val MERCHANT_HANDLES = listOf(
        "paytmqr", "bharatpe", "merchant", "razorpay", "payu", "billdesk", "gpay"
    )

    private val PHONE = Regex("""^(?:\+?91)?\d{10}$""")
    private val VPA = Regex("""^([A-Za-z0-9._\-]{2,})@([A-Za-z]{2,})$""")
    private val REF_DIGITS = Regex("""(?<![A-Za-z0-9])\d{6,}(?![A-Za-z0-9])""")
    private val LEADING_NOISE = Regex("""^(?:POS|UPI|NEFT|IMPS|ACH|NACH|ECS|MMT)[/\-: ]+""", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("""\s+""")
    private val HAS_LETTER = Regex("""[A-Za-z]""")

    /**
     * Patterns that pull a counterparty out of a raw bank message, in the order
     * they are tried. Only used when the parser captured no party.
     */
    private val RECOVERY = listOf(
        Regex("""(?:from|to)\s+VPA\s+([A-Za-z0-9._\-]+@[A-Za-z]{2,})""", RegexOption.IGNORE_CASE),
        Regex("""\bVPA\s+([A-Za-z0-9._\-]+@[A-Za-z]{2,})""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:to|from)\s+([A-Za-z0-9._\-]+@[A-Za-z]{2,})""", RegexOption.IGNORE_CASE),
        Regex("""UPI/(?:P2A|P2M)/\d+/([^/\n]{2,40})""", RegexOption.IGNORE_CASE),
        Regex("""\btrf\s+to\s+(.{2,40}?)\s+Ref""", RegexOption.IGNORE_CASE),
        Regex("""\btowards\s+(.{2,40}?)(?:\s+UMRN|\s+Ref|[.,]|$)""", RegexOption.IGNORE_CASE),
        Regex("""\bat\s+(.{2,40}?)\s+on\s""", RegexOption.IGNORE_CASE),
        Regex("""\bfor\s+(.{2,40}?)\s+via\b""", RegexOption.IGNORE_CASE),
        Regex("""\bInfo[:\-]\s*([^.\n]{2,40})""", RegexOption.IGNORE_CASE)
    )

    /** The payee for one transaction, or null when the message never named one. */
    fun of(t: Txn): Payee? = canonical(t.party) ?: recover(t.body)

    /** Reads a payee out of a raw message the parser did not capture one from. */
    fun recover(body: String): Payee? {
        for (r in RECOVERY) {
            val hit = r.find(body)?.groupValues?.getOrNull(1) ?: continue
            val p = canonical(hit)
            if (p != null) return p
        }
        return null
    }

    /**
     * Turns one raw counterparty string into a [Payee], or null when what is
     * left after cleaning is not a name.
     */
    fun canonical(raw: String?): Payee? {
        val start = raw?.trim()?.replace(SPACES, " ")?.ifBlank { null } ?: return null

        VPA.find(start)?.let { m ->
            val handle = m.groupValues[1]
            val low = handle.lowercase(Locale.ENGLISH)
            val kind = when {
                MERCHANT_HANDLES.any { low.startsWith(it) } -> PayeeKind.MERCHANT
                Regex("""^q\d""").containsMatchIn(low) -> PayeeKind.MERCHANT
                else -> PayeeKind.PERSON
            }
            if (PHONE.matches(handle)) {
                val digits = handle.takeLast(10)
                return Payee(digits, digits, PayeeKind.PERSON)
            }
            val tokens = tokenise(handle)
            val key = keyOf(tokens)
            if (key in BLOCKED) return null
            return Payee(key, display(tokens), kind)
        }

        if (PHONE.matches(start.replace(" ", ""))) {
            val digits = start.replace(" ", "").takeLast(10)
            return Payee(digits, digits, PayeeKind.PERSON)
        }

        val tokens = tokenise(strip(start))
        val key = keyOf(tokens)
        if (key in BLOCKED || !HAS_LETTER.containsMatchIn(key)) return null
        return Payee(key, display(tokens), PayeeKind.MERCHANT)
    }

    /**
     * Removes the wrapping a payment rail puts around the shop name: the gateway
     * prefix, the rail prefix and the reference number.
     */
    private fun strip(s: String): String {
        var v = s
        if (v.contains('*')) {
            val parts = v.split('*').map { it.trim() }.filter { it.isNotEmpty() }
            val kept = parts.filter { part ->
                val low = part.lowercase(Locale.ENGLISH)
                low !in AGGREGATORS && HAS_LETTER.containsMatchIn(part)
            }
            v = kept.maxByOrNull { it.length } ?: parts.joinToString(" ")
        }
        v = LEADING_NOISE.replace(v, "")
        v = REF_DIGITS.replace(v, " ")
        return v
    }

    /** Splits into words, drops company suffixes while a real word remains. */
    private fun tokenise(s: String): List<String> {
        val words = s.split(Regex("""[^A-Za-z0-9]+"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val out = words.toMutableList()
        while (out.size > 1 && out.last().lowercase(Locale.ENGLISH) in SUFFIXES) {
            out.removeAt(out.size - 1)
        }
        return out
    }

    private fun keyOf(tokens: List<String>): String =
        tokens.joinToString("") { it.lowercase(Locale.ENGLISH) }

    /** "SWIGGY LTD" reads better as "Swiggy". Short words stay shouting: "KFC". */
    private fun display(tokens: List<String>): String =
        tokens.joinToString(" ") { w ->
            if (w.length <= 3) w.uppercase(Locale.ENGLISH)
            else w.substring(0, 1).uppercase(Locale.ENGLISH) +
                    w.substring(1).lowercase(Locale.ENGLISH)
        }.ifBlank { "Unknown" }
}

/**
 * Remembers the payee worked out for each transaction.
 *
 * Every change to the database rebuilds the whole rollup, and re-running nine
 * regular expressions over every stored message each time would be wasteful. A
 * payee never changes once the row is written, so it is worked out once.
 */
class PayeeCache(private val limit: Int = 10_000) {
    private val map = HashMap<Long, Payee?>()

    // Synchronized: the home rollup and the Activity list are built on separate
    // Dispatchers.Default workers and share this one cache.
    @Synchronized
    fun of(t: Txn): Payee? {
        if (map.containsKey(t.id)) return map[t.id]
        if (map.size >= limit) map.clear()
        val p = Payees.of(t)
        map[t.id] = p
        return p
    }
}
