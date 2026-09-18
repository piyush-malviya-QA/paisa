package dev.piyush.paisa

import dev.piyush.paisa.data.Account
import dev.piyush.paisa.data.Insights
import dev.piyush.paisa.data.PayeeCache
import dev.piyush.paisa.data.STATUS_ORDINARY
import dev.piyush.paisa.data.STATUS_POSTED
import dev.piyush.paisa.data.TYPE_BANK
import dev.piyush.paisa.data.Txn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Moving your own money between your own accounts is not spending, and it is not
 * income when it lands. Both balances still move; only the totals ignore it.
 *
 * The pairing is on the UTR both banks print, never on amount and time. These tests
 * exist mostly to hold that line: the amount-and-time version of this would pass the
 * happy path and quietly cancel a real expense against unrelated real income.
 */
class SelfTransferTotalsTest {

    private val hdfc = Account("HDFC:9554", "HDFC", "9554", TYPE_BANK, "HDFC 9554")
    private val kotak = Account("KOTAK:0068", "KOTAK", "0068", TYPE_BANK, "Kotak 0068")
    private val accounts = listOf(hdfc, kotak)

    private val day = 24L * 60 * 60 * 1000
    private val t0 = 1_756_000_000_000L
    private val ref = "HDFCR52026090253619976"

    private var nextId = 1L

    private fun txn(
        kind: String, amount: Double, accountId: String, ts: Long,
        ruleId: String? = null, transferRef: String? = null,
        status: String = STATUS_ORDINARY
    ) = Txn(
        id = nextId++, smsKey = "k${nextId}", accountId = accountId, ts = ts, kind = kind,
        amount = amount, party = null, ruleId = ruleId, statedBalance = null,
        availableLimit = null, currency = "INR", confidence = 1.0, needsReview = false,
        sender = "s", body = "b", status = status, transferRef = transferRef
    )

    private fun outLeg(ts: Long, amount: Double = 378000.0, r: String? = ref) =
        txn("DEBIT", amount, hdfc.id, ts, "HDFC_RTGS_OUT", r, STATUS_POSTED)

    private fun inLeg(ts: Long, amount: Double = 378000.0, r: String? = ref, acct: String = kotak.id) =
        txn("CREDIT", amount, acct, ts, "KOTAK_RTGS_IN", r)

    private fun compute(txns: List<Txn>, now: Long = t0 + day) =
        Insights.compute(accounts, txns.sortedBy { it.ts }, now, PayeeCache())

    // ------------------------------------------------------------ the pair cancels

    @Test fun ownTransferCountsAsNeitherSpendNorIncome() {
        val ins = compute(listOf(outLeg(t0), inLeg(t0 + 60_000)))

        assertEquals("sending it to yourself is not spending", 0.0, ins.spendThisMonth, 0.001)
        assertEquals("and receiving it is not income", 0.0, ins.incomeThisMonth, 0.001)
        assertEquals(1, ins.internalTransfersExcluded)
    }

    /** Only the totals ignore it. Each account's own balance still has to move. */
    @Test fun theBalancesStillMove() {
        val txns = listOf(outLeg(t0), inLeg(t0 + 60_000))
        val p = dev.piyush.paisa.data.Portfolio.compute(accounts, txns, emptyList())

        val out = p.banks.single { it.account.id == hdfc.id }
        val into = p.banks.single { it.account.id == kotak.id }
        assertEquals(1, out.snap.txnCount)
        assertEquals(1, into.snap.txnCount)
    }

    // ------------------------------------------------------------ what must NOT cancel

    /**
     * The case that rules out matching on amount and time: a payment to a friend and
     * an unrelated credit of the same value days apart. Cancelling these would hide a
     * real expense and real income at once.
     */
    @Test fun unrelatedTransfersOfTheSameAmountBothCount() {
        val ins = compute(
            listOf(
                outLeg(t0, r = "HDFCR00000000000000001"),
                inLeg(t0 + 2 * day, r = "SBIN00000000000000002")
            )
        )

        assertEquals(378000.0, ins.spendThisMonth, 0.001)
        assertEquals(378000.0, ins.incomeThisMonth, 0.001)
        assertEquals(0, ins.internalTransfersExcluded)
    }

    /** Their bank's SMS lands on their phone, so there is no credit here to pair. */
    @Test fun aTransferToSomebodyElseIsSpending() {
        val ins = compute(listOf(outLeg(t0)))

        assertEquals(378000.0, ins.spendThisMonth, 0.001)
        assertEquals(0, ins.internalTransfersExcluded)
    }

    /** A leg with no reference has nothing to pair on and must not be guessed at. */
    @Test fun legsWithoutAReferenceDoNotPair() {
        val ins = compute(listOf(outLeg(t0, r = null), inLeg(t0 + 60_000, r = null)))

        assertEquals(378000.0, ins.spendThisMonth, 0.001)
        assertEquals(378000.0, ins.incomeThisMonth, 0.001)
    }

    /** Sharing a UTR is not enough on its own - the rules have to say which leg is which. */
    @Test fun sameRefOnUntaggedRulesDoesNotPair() {
        val ins = compute(
            listOf(
                txn("DEBIT", 378000.0, hdfc.id, t0, "HDFC_UPI_OUT", ref),
                txn("CREDIT", 378000.0, kotak.id, t0 + 60_000, "KOTAK_UPI_IN", ref)
            )
        )

        assertEquals(378000.0, ins.spendThisMonth, 0.001)
        assertEquals(378000.0, ins.incomeThisMonth, 0.001)
    }

    /**
     * A reversal comes back to the account it left, carrying the original UTR.
     * Pairing it with the original would cancel a debit that really happened.
     */
    @Test fun aReversalBackToTheSameAccountDoesNotCancelTheOriginal() {
        val ins = compute(
            listOf(outLeg(t0), inLeg(t0 + 60_000, acct = hdfc.id))
        )

        assertEquals("the debit still stands", 378000.0, ins.spendThisMonth, 0.001)
        assertEquals(0, ins.internalTransfersExcluded)
    }

    // ------------------------------------------------------------ boundaries

    /**
     * Sent on the last day of one month, received on the first of the next. Pairing
     * has to see the whole list, not one month of it, or each month keeps a half.
     */
    @Test fun aPairSplitAcrossMonthsStillCancels() {
        val sep30 = Insights.monthStart(t0) + (27 * day) + (23 * 60 * 60 * 1000)
        val oct1 = Insights.addMonths(Insights.monthStart(t0), 1) + (2 * 60 * 60 * 1000)
        val txns = listOf(outLeg(sep30), inLeg(oct1))

        assertEquals("the sending month keeps no spending",
            0.0, Insights.spendInPeriod(txns, accounts, Insights.monthStart(sep30)), 0.001)
        assertEquals("nor the receiving month",
            0.0, Insights.spendInPeriod(txns, accounts, Insights.monthStart(oct1)), 0.001)
    }

    /** One credit cannot settle two different transfers. */
    @Test fun pairingIsOneToOne() {
        val ins = compute(listOf(outLeg(t0), outLeg(t0 + 1_000), inLeg(t0 + 60_000)))

        assertEquals("only the paired half drops out", 378000.0, ins.spendThisMonth, 0.001)
        assertEquals(0.0, ins.incomeThisMonth, 0.001)
        assertEquals(1, ins.internalTransfersExcluded)
    }

    /** The budget check and the home screen read the same number. */
    @Test fun budgetCheckAgreesWithTheHomeScreen() {
        val txns = listOf(outLeg(t0), inLeg(t0 + 60_000))
        assertEquals(
            compute(txns).spendThisMonth,
            Insights.spendInPeriod(txns, accounts, Insights.monthStart(t0)),
            0.001
        )
    }

    /** A transfer still waiting on its bank was never in the totals to begin with. */
    @Test fun unconfirmedTransfersArePairedByNothing() {
        val pending = outLeg(t0).copy(needsReview = true,
            status = dev.piyush.paisa.data.STATUS_AWAITING_CONFIRMATION, transferRef = null)
        val ins = compute(listOf(pending, inLeg(t0 + 60_000)))

        assertEquals(0.0, ins.spendThisMonth, 0.001)
        assertEquals("the credit really did arrive", 378000.0, ins.incomeThisMonth, 0.001)
        assertTrue(ins.internalTransfersExcluded == 0)
    }
}
