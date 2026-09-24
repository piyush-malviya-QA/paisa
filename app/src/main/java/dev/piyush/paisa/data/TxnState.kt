package dev.piyush.paisa.data

/**
 * The one place that knows which combinations of [Txn.status], [Txn.needsReview],
 * [Txn.accountId] and [Txn.transferRef] are legal.
 *
 * Three fields describing one lifecycle can drift apart - a row that is POSTED but
 * still flagged for review counts in the balance while sitting in the review queue,
 * and nothing about either screen makes that visible. Every write goes through
 * Repo.persist, which refuses a row this rejects, so no path - ingest, reconcile or
 * a button in the UI - can create one.
 *
 * Pure on purpose: no Android, no Room, so every combination is cheap to test.
 */
object TxnState {

    fun violations(t: Txn): List<String> = when (t.status) {
        // Not in a transfer workflow: legacy rows, ordinary transactions, and the
        // receiving leg of a transfer, which was never pending in the first place.
        STATUS_ORDINARY -> emptyList()

        STATUS_AWAITING_CONFIRMATION -> buildList {
            if (!t.needsReview) add("AWAITING_CONFIRMATION must be needsReview")
            if (t.accountId == null) add("AWAITING_CONFIRMATION must name an account")
            if (t.transferRef != null) add("AWAITING_CONFIRMATION must not have a ref yet")
        }

        STATUS_POSTED -> buildList {
            if (t.needsReview) add("POSTED must not be needsReview")
            if (t.accountId == null) add("POSTED must name an account")
            if (t.transferRef == null) add("POSTED must carry the ref it was confirmed by")
        }

        // The user posted it themselves, without the bank confirming. There is no ref
        // to carry, which is exactly why this cannot be POSTED.
        STATUS_MANUALLY_POSTED -> buildList {
            if (t.needsReview) add("MANUALLY_POSTED must not be needsReview")
            if (t.accountId == null) add("MANUALLY_POSTED must name an account")
            if (t.transferRef != null) add("MANUALLY_POSTED must not carry a ref")
        }

        // A completion notice naming no account, which could not be matched.
        STATUS_UNMATCHED_CONFIRMATION -> buildList {
            if (!t.needsReview) add("UNMATCHED_CONFIRMATION must be needsReview")
            if (t.accountId != null) add("UNMATCHED_CONFIRMATION must not name an account")
        }

        else -> listOf("unknown status ${t.status}")
    }

    fun check(t: Txn) {
        val bad = violations(t)
        require(bad.isEmpty()) { "illegal transaction state: ${bad.joinToString("; ")}" }
    }
}
