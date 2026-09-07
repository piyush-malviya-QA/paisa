package dev.piyush.paisa

import dev.piyush.paisa.data.*
import org.junit.Assert.*
import org.junit.Test

class BalanceTest {

    private fun acc(type: String = TYPE_BANK, limit: Double? = null) =
        Account("X:1111:$type", "X", "1111", type, "Test", creditLimit = limit)

    private fun txn(ts: Long, kind: String, amt: Double?, bal: Double? = null, avl: Double? = null) =
        Txn(smsKey = "k$ts", accountId = "X:1111:B", ts = ts, kind = kind, amount = amt,
            party = null, ruleId = "T", statedBalance = bal, availableLimit = avl,
            currency = "INR", confidence = 1.0, needsReview = false, sender = "S", body = "b")

    @Test
    fun noAnchorMeansNeedsBalance() {
        val s = Balance.compute(acc(), listOf(txn(1, "DEBIT", 100.0)), null)
        assertEquals(BalStatus.NEEDS_BALANCE, s.status)
        assertNull(s.balance)
    }

    @Test
    fun smsBalanceBecomesTheAnchorAndRollsForward() {
        val txns = listOf(
            txn(1, "DEBIT", 100.0, bal = 900.0),   // bank says 900
            txn(2, "DEBIT", 50.0),                 // no balance in SMS
            txn(3, "CREDIT", 200.0)                // no balance in SMS
        )
        val s = Balance.compute(acc(), txns, null)
        assertEquals(1050.0, s.balance!!, 0.001)
        assertEquals(BalStatus.ESTIMATED, s.status)
        assertEquals(3, s.txnCount)
    }

    @Test
    fun manualBalanceWorksWhenNoSmsEverStatesOne() {
        val txns = listOf(txn(10, "DEBIT", 40.0), txn(20, "DEBIT", 60.0))
        val s = Balance.compute(acc(), txns, ManualAnchor(1, "X:1111:BANK", 5, 1000.0))
        assertEquals(900.0, s.balance!!, 0.001)
    }

    @Test
    fun manualAnchorIgnoresOlderTransactions() {
        val txns = listOf(txn(10, "DEBIT", 999.0), txn(30, "DEBIT", 100.0))
        val s = Balance.compute(acc(), txns, ManualAnchor(1, "X:1111:BANK", 20, 500.0))
        assertEquals(400.0, s.balance!!, 0.001)
    }

    @Test
    fun driftIsReportedNotHidden() {
        val txns = listOf(
            txn(1, "DEBIT", 100.0, bal = 1000.0),
            txn(2, "DEBIT", 100.0),                 // app now thinks 900
            txn(3, "DEBIT", 100.0, bal = 700.0)     // bank says 700 -> 100 went missing
        )
        val s = Balance.compute(acc(), txns, null)
        assertEquals(700.0, s.balance!!, 0.001)
        assertEquals(1, s.drifts.size)
        assertEquals(-100.0, s.drifts[0].amount, 0.001)
        assertEquals(BalStatus.CONFIRMED, s.status)
    }

    @Test
    fun cardOutstandingUsesLimitMinusAvailable() {
        val a = acc(TYPE_CARD, limit = 100000.0)
        val txns = listOf(
            txn(1, "CARD_SPEND", 5000.0, avl = 95000.0),   // owed 5000
            txn(2, "CARD_SPEND", 2000.0),                  // owed 7000
            txn(3, "CARD_PAYMENT", 3000.0)                 // owed 4000
        )
        val s = Balance.compute(a, txns, null)
        assertEquals(4000.0, s.balance!!, 0.001)
        assertEquals(7000.0, s.spentThisPeriod, 0.001)
    }

    @Test
    fun cardWithoutLimitNeedsTheUser() {
        val s = Balance.compute(acc(TYPE_CARD), listOf(txn(1, "CARD_SPEND", 500.0, avl = 90000.0)), null)
        assertEquals(BalStatus.NEEDS_BALANCE, s.status)
    }
}
