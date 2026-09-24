package dev.piyush.paisa.data

/**
 * Decides whether a completion notice may post a pending transfer.
 *
 * A bank sends an RTGS as two messages: "initiated", which names the account but
 * proves nothing because the transfer can still fail, and a completion notice, which
 * proves the money left but names no account. Only together do they describe one
 * debit - so the two have to be matched, and the initiation carries no reference to
 * match on. Amount and time are all there is.
 *
 * That is weak evidence, so the rule here is to refuse rather than guess: one
 * candidate posts, anything else goes to review. Two transfers of the same value in
 * a day is ordinary, and picking "the most recent" would eventually clear the wrong
 * one - a silently wrong balance, which is worse than an item the user has to look at.
 *
 * Pure: no Android, no Room. [Decision.AlreadyApplied] is not produced here because
 * only the database can answer that, and only after the write it lost.
 */
object TransferReconciler {

    /** A completion may lag its initiation by up to a day. */
    const val CONFIRM_WINDOW_MS = 24L * 60 * 60 * 1000

    /**
     * Absorbs disagreement between the two clocks a timestamp can come from: the PDU
     * timestamp on a live message and content://sms/inbox's own date column differ by
     * seconds for the same message, so a completion can look fractionally older than
     * the initiation it completes.
     */
    const val CONFIRM_SKEW_MS = 5L * 60 * 1000

    /**
     * One predicate, used to build the query range in both directions, so the forward
     * and reverse paths cannot drift apart.
     */
    fun pairable(initiationTs: Long, confirmationTs: Long): Boolean =
        (confirmationTs - initiationTs) in -CONFIRM_SKEW_MS..CONFIRM_WINDOW_MS

    /** Money compares as rounded paise. 100000.00 must never match 100000.50. */
    fun paise(amount: Double): Long = Math.round(amount * 100)

    sealed interface Decision {
        data class Post(val pendingId: Long, val ref: String, val postedTs: Long) : Decision
        /** The UTR already has a source debit; ignore, and do NOT file a review row. */
        object AlreadyApplied : Decision
        object NoMatch : Decision
        object Ambiguous : Decision
    }

    /**
     * [candidates] comes from a LIMIT 2 query: the question is whether there is more
     * than one, never which is newest.
     */
    fun decide(candidates: List<Txn>, ref: String?, confirmationTs: Long): Decision {
        // No reference means nothing to stamp the posted row with, and a POSTED row
        // without one cannot satisfy the state invariants. Send it to review instead.
        if (ref == null) return Decision.NoMatch
        val viable = candidates.filter { pairable(it.ts, confirmationTs) }
        return when (viable.size) {
            1 -> Decision.Post(viable[0].id, ref, confirmationTs)
            0 -> Decision.NoMatch
            else -> Decision.Ambiguous
        }
    }
}
