package dev.piyush.paisa

import dev.piyush.paisa.data.STATUS_AWAITING_CONFIRMATION
import dev.piyush.paisa.data.STATUS_MANUALLY_POSTED
import dev.piyush.paisa.data.STATUS_ORDINARY
import dev.piyush.paisa.data.STATUS_POSTED
import dev.piyush.paisa.data.STATUS_UNMATCHED_CONFIRMATION
import dev.piyush.paisa.data.Txn
import dev.piyush.paisa.data.TxnState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Status, needsReview, accountId and transferRef describe one lifecycle between them,
 * and nothing stops them disagreeing except this. A row that is POSTED while still
 * flagged for review counts in the balance and sits in the review queue at the same
 * time, and neither screen shows anything odd.
 */
class TxnStateTest {

    private fun txn(
        status: String, needsReview: Boolean, accountId: String? = "HDFC:9554",
        transferRef: String? = null
    ) = Txn(
        smsKey = "k", accountId = accountId, ts = 1L, kind = "DEBIT", amount = 1.0,
        party = null, ruleId = null, statedBalance = null, availableLimit = null,
        currency = "INR", confidence = 1.0, needsReview = needsReview,
        sender = "s", body = "b", status = status, transferRef = transferRef
    )

    @Test fun legalStatesPass() {
        listOf(
            txn(STATUS_ORDINARY, needsReview = false),
            txn(STATUS_ORDINARY, needsReview = true),
            txn(STATUS_ORDINARY, needsReview = false, accountId = null),
            txn(STATUS_AWAITING_CONFIRMATION, needsReview = true),
            txn(STATUS_POSTED, needsReview = false, transferRef = "UTR123456"),
            txn(STATUS_MANUALLY_POSTED, needsReview = false),
            txn(STATUS_UNMATCHED_CONFIRMATION, needsReview = true, accountId = null)
        ).forEach { assertEquals("should be legal: ${it.status}", emptyList<String>(), TxnState.violations(it)) }
    }

    /** Every legacy row keeps whatever needsReview it had, which is why ORDINARY is the default. */
    @Test fun ordinaryAcceptsAnythingSoTheMigrationCannotCreateABadRow() {
        assertTrue(TxnState.violations(txn(STATUS_ORDINARY, needsReview = true)).isEmpty())
        assertTrue(TxnState.violations(txn(STATUS_ORDINARY, needsReview = false)).isEmpty())
    }

    @Test fun awaitingConfirmationMustWaitInReviewWithAnAccountAndNoRef() {
        assertTrue(TxnState.violations(txn(STATUS_AWAITING_CONFIRMATION, needsReview = false)).isNotEmpty())
        assertTrue(TxnState.violations(
            txn(STATUS_AWAITING_CONFIRMATION, needsReview = true, accountId = null)).isNotEmpty())
        assertTrue("nothing has confirmed it, so it cannot hold a ref", TxnState.violations(
            txn(STATUS_AWAITING_CONFIRMATION, needsReview = true, transferRef = "UTR123456")).isNotEmpty())
    }

    @Test fun postedMustCarryTheRefItWasConfirmedBy() {
        assertTrue(TxnState.violations(txn(STATUS_POSTED, needsReview = false)).isNotEmpty())
        assertTrue(TxnState.violations(
            txn(STATUS_POSTED, needsReview = true, transferRef = "UTR123456")).isNotEmpty())
        assertTrue(TxnState.violations(
            txn(STATUS_POSTED, needsReview = false, accountId = null, transferRef = "UTR123456")).isNotEmpty())
    }

    /** The user posted it without the bank; there is no ref, which is why it is not POSTED. */
    @Test fun manuallyPostedHasNoRef() {
        assertTrue(TxnState.violations(
            txn(STATUS_MANUALLY_POSTED, needsReview = false, transferRef = "UTR123456")).isNotEmpty())
        assertTrue(TxnState.violations(txn(STATUS_MANUALLY_POSTED, needsReview = true)).isNotEmpty())
    }

    @Test fun unmatchedConfirmationNamesNoAccount() {
        assertTrue(TxnState.violations(
            txn(STATUS_UNMATCHED_CONFIRMATION, needsReview = true)).isNotEmpty())
        assertTrue(TxnState.violations(
            txn(STATUS_UNMATCHED_CONFIRMATION, needsReview = false, accountId = null)).isNotEmpty())
    }

    @Test fun unknownStatusIsRejected() {
        assertTrue(TxnState.violations(txn("SOMETHING_ELSE", needsReview = false)).isNotEmpty())
    }
}
