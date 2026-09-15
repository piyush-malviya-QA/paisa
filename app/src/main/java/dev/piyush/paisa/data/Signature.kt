package dev.piyush.paisa.data

/**
 * Reduces a message to its *template*: the wording a bank reuses every time,
 * with the values that change from one copy to the next masked out.
 *
 * Two messages with the same signature are the same notice with different
 * numbers filled in — the same monthly SIP warning at a different amount on a
 * different date. That is what lets "this is not a transaction" mean something
 * more than "hide this one row".
 *
 * Deliberately blunt about what counts as a value: every run of digits becomes
 * a single `#`, including the digits inside an account mask, so a rule learned
 * on one account matches the same notice sent about another. The trade is that
 * two genuinely different templates could collide; keeping [LIMIT] generous
 * enough to reach past a bank's boilerplate preamble is what guards against it.
 */
object Signature {

    /** How much of a message decides its identity. Past this, messages diverge on values, not wording. */
    private const val LIMIT = 120

    private val SPACE = Regex("""\s+""")
    private val NUMBERS = Regex("""[\d][\d,.]*""")

    fun of(body: String): String =
        body.replace(SPACE, " ")
            .replace(NUMBERS, "#")
            .take(LIMIT)
}
