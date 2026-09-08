package dev.piyush.paisa

import dev.piyush.paisa.data.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

/**
 * Every figure the home screen shows comes from here, so these are the numbers
 * on the screen. The month is pinned to a fixed date, because "this month" has
 * to mean the same thing on every run.
 */
class InsightsTest {

    private var nextId = 1L

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12): Long =
        Calendar.getInstance().apply {
            clear(); set(year, month - 1, day, hour, 0, 0)
        }.timeInMillis

    /** 8 September 2025. Day 8 of a 30 day month, after a 31 day August. */
    private val now = at(2025, 9, 8)

    private fun bank(id: String = "A") = Account(id, id, "1111", TYPE_BANK, id)
    private fun card(id: String = "C") = Account(id, id, "2222", TYPE_CARD, id, creditLimit = 100000.0)

    private fun txn(
        acc: String, ts: Long, kind: String, amt: Double,
        party: String? = null, review: Boolean = false, body: String = "b"
    ) = Txn(
        id = nextId++, smsKey = "k${nextId}", accountId = acc, ts = ts, kind = kind,
        amount = amt, party = party, ruleId = "T", statedBalance = null,
        availableLimit = null, currency = "INR", confidence = 1.0,
        needsReview = review, sender = "S", body = body
    )

    private fun run(accounts: List<Account>, txns: List<Txn>) =
        Insights.compute(accounts, txns.sortedBy { it.ts }, now, PayeeCache())

    // ------------------------------------------------------------ the bill fix

    @Test
    fun aCardBillPaymentIsNotCountedTwice() {
        val txns = listOf(
            txn("C", at(2025, 9, 2), "CARD_SPEND", 500.0, "SWIGGY"),
            txn("C", at(2025, 9, 5), "CARD_PAYMENT", 500.0),
            txn("A", at(2025, 9, 5), "DEBIT", 500.0, "HDFC CARD PAYMENT")
        )
        val ins = run(listOf(bank(), card()), txns)
        assertEquals(500.0, ins.spendThisMonth, 0.001)
        assertEquals(1, ins.internalTransfersExcluded)
    }

    @Test
    fun cardBillMatchingNamesTheBankDebitAndNothingElse() {
        val spend = txn("C", at(2025, 9, 2), "CARD_SPEND", 500.0)
        val payment = txn("C", at(2025, 9, 5), "CARD_PAYMENT", 500.0)
        val debit = txn("A", at(2025, 9, 5), "DEBIT", 500.0)
        val other = txn("A", at(2025, 9, 6), "DEBIT", 500.0)
        val ids = Insights.cardBillIds(
            listOf(spend, payment, debit, other).sortedBy { it.ts },
            listOf(bank(), card())
        )
        assertEquals(setOf(debit.id), ids)
    }

    @Test
    fun aBankDebitFarFromTheCardPaymentStillCounts() {
        val txns = listOf(
            txn("C", at(2025, 9, 1), "CARD_PAYMENT", 700.0),
            txn("A", at(2025, 9, 7), "DEBIT", 700.0)
        )
        val ins = run(listOf(bank(), card()), txns)
        assertEquals(700.0, ins.spendThisMonth, 0.001)
        assertEquals(0, ins.internalTransfersExcluded)
    }

    // ------------------------------------------------------- month comparison

    @Test
    fun lastMonthIsComparedOverTheSameDaysOnly() {
        val txns = listOf(
            txn("A", at(2025, 8, 3), "DEBIT", 100.0),
            txn("A", at(2025, 8, 20), "DEBIT", 900.0),
            txn("A", at(2025, 9, 5), "DEBIT", 300.0)
        )
        val ins = run(listOf(bank()), txns)
        assertTrue(ins.hasLastMonth)
        assertEquals(300.0, ins.spendThisMonth, 0.001)
        assertEquals(100.0, ins.spendSameDaysLastMonth, 0.001)
        assertEquals(1000.0, ins.spendLastMonthFull, 0.001)
    }

    @Test
    fun theCurveIsARunningTotalPerDayUpToToday() {
        val txns = listOf(
            txn("A", at(2025, 9, 1), "DEBIT", 100.0),
            txn("A", at(2025, 9, 5), "DEBIT", 200.0)
        )
        val ins = run(listOf(bank()), txns)
        assertEquals(8, ins.cumulativeThis.size)
        assertEquals(8, ins.dayOfMonth)
        assertEquals(30, ins.daysThisMonth)
        assertEquals(
            listOf(100.0, 100.0, 100.0, 100.0, 300.0, 300.0, 300.0, 300.0),
            ins.cumulativeThis
        )
    }

    @Test
    fun lastMonthsCurveCoversItsWholeLength() {
        val ins = run(listOf(bank()), listOf(txn("A", at(2025, 8, 4), "DEBIT", 50.0)))
        assertEquals(31, ins.cumulativeLast.size)
        assertEquals(50.0, ins.cumulativeLast.last(), 0.001)
    }

    @Test
    fun monthBarsRunOldestFirstAndStopAtSix() {
        val txns = (1..8).map { m -> txn("A", at(2025, m, 10), "DEBIT", m * 10.0) }
        val ins = run(listOf(bank()), txns)
        assertEquals(6, ins.months.size)
        assertEquals(Insights.monthStart(at(2025, 4, 1)), ins.months.first().start)
        assertEquals(Insights.monthStart(now), ins.months.last().start)
    }

    // ---------------------------------------------------------------- payees

    @Test
    fun onePayeeWrittenTwoWaysIsOneRow() {
        val txns = listOf(
            txn("A", at(2025, 9, 2), "DEBIT", 100.0, "SWIGGY"),
            txn("A", at(2025, 9, 4), "DEBIT", 200.0, "Swiggy Ltd")
        )
        val ins = run(listOf(bank()), txns)
        assertEquals(1, ins.topPayees.size)
        assertEquals(300.0, ins.topPayees[0].total, 0.001)
        assertEquals(2, ins.topPayees[0].count)
    }

    @Test
    fun coverageReportsTheShareOfSpendingThatNamesSomeone() {
        val txns = listOf(
            txn("A", at(2025, 9, 2), "DEBIT", 300.0, "SWIGGY"),
            txn("A", at(2025, 9, 3), "DEBIT", 100.0, null, body = "Rs.100 debited. Avl bal 5")
        )
        val ins = run(listOf(bank()), txns)
        assertEquals(400.0, ins.spendThisMonth, 0.001)
        assertEquals(0.75, ins.payeeCoverage, 0.001)
    }

    @Test
    fun aHandleCountsAsAPersonAndAShopNameAsAShop() {
        val txns = listOf(
            txn("A", at(2025, 9, 2), "DEBIT", 100.0, "ramesh@okhdfc"),
            txn("A", at(2025, 9, 3), "DEBIT", 200.0, "SWIGGY")
        )
        val ins = run(listOf(bank()), txns)
        assertEquals(100.0, ins.peopleTotal, 0.001)
        assertEquals(200.0, ins.merchantTotal, 0.001)
    }

    @Test
    fun aRiseAgainstLastMonthIsReported() {
        val txns = listOf(
            txn("A", at(2025, 8, 2), "DEBIT", 100.0, "SWIGGY"),
            txn("A", at(2025, 9, 2), "DEBIT", 400.0, "SWIGGY")
        )
        val ins = run(listOf(bank()), txns)
        val mv = ins.movers.single { it.payee.key == "swiggy" }
        assertEquals(300.0, mv.delta, 0.001)
    }

    @Test
    fun aPayeeNeverPaidBeforeIsNew() {
        val txns = listOf(
            txn("A", at(2025, 8, 2), "DEBIT", 100.0, "SWIGGY"),
            txn("A", at(2025, 9, 2), "DEBIT", 400.0, "BLINKIT")
        )
        val ins = run(listOf(bank()), txns)
        assertEquals(listOf("blinkit"), ins.newPayees.map { it.payee.key })
    }

    @Test
    fun incomeIsListedByWhoSentIt() {
        val txns = listOf(
            txn("A", at(2025, 9, 2), "CREDIT", 50000.0, "ACME PAYROLL"),
            txn("A", at(2025, 9, 3), "CARD_PAYMENT", 900.0, "SOMETHING")
        )
        val ins = run(listOf(bank(), card()), txns)
        assertEquals(50000.0, ins.incomeThisMonth, 0.001)
        assertEquals(listOf("acmepayroll"), ins.topSources.map { it.payee.key })
    }

    // -------------------------------------------------------------- repeats

    @Test
    fun aFixedMonthlyPaymentIsFoundWithoutACategory() {
        val txns = (4..8).map { m -> txn("A", at(2025, m, 3), "DEBIT", 15000.0, "GREEN HOMES RENT") }
        val ins = run(listOf(bank()), txns)
        val r = ins.repeats.single()
        assertEquals("greenhomesrent", r.payee.key)
        assertEquals(15000.0, r.typical, 0.001)
        assertEquals(5, r.monthsSeen)
        assertEquals(3, r.expectedDay)
        assertFalse(r.seenThisMonth)
        assertEquals(listOf("greenhomesrent"), ins.missedRepeats.map { it.payee.key })
    }

    @Test
    fun aRepeatAlreadyPaidThisMonthIsNotMissed() {
        val txns = (4..9).map { m -> txn("A", at(2025, m, 3), "DEBIT", 15000.0, "GREEN HOMES RENT") }
        val ins = run(listOf(bank()), txns)
        assertTrue(ins.repeats.single().seenThisMonth)
        assertTrue(ins.missedRepeats.isEmpty())
    }

    @Test
    fun aWanderingAmountIsNotARepeat() {
        val amounts = listOf(1000.0, 4000.0, 900.0, 7000.0, 1200.0)
        val txns = (4..8).mapIndexed { i, m ->
            txn("A", at(2025, m, 3), "DEBIT", amounts[i], "CORNER SHOP")
        }
        assertTrue(run(listOf(bank()), txns).repeats.isEmpty())
    }

    @Test
    fun aWeeklyPaymentIsNotAMonthlyRepeat() {
        val txns = (0..11).map { w ->
            txn("A", at(2025, 7, 1) + w * 7L * 24 * 60 * 60 * 1000, "DEBIT", 300.0, "CORNER SHOP")
        }
        assertTrue(run(listOf(bank()), txns).repeats.isEmpty())
    }

    @Test
    fun twoMonthsAreNotEnoughForARepeat() {
        val txns = listOf(
            txn("A", at(2025, 7, 3), "DEBIT", 500.0, "GYM"),
            txn("A", at(2025, 8, 3), "DEBIT", 500.0, "GYM"),
            txn("A", at(2025, 8, 4), "DEBIT", 500.0, "GYM")
        )
        assertTrue(run(listOf(bank()), txns).repeats.isEmpty())
    }

    // ---------------------------------------------------------------- shape

    @Test
    fun noSpendDaysCountFromTheFirstDayWithData() {
        val txns = listOf(
            txn("A", at(2025, 9, 1), "DEBIT", 100.0),
            txn("A", at(2025, 9, 5), "DEBIT", 200.0)
        )
        val ins = run(listOf(bank()), txns)
        assertEquals(8, ins.daysOfHistory)
        assertEquals(6, ins.noSpendDays)
        assertEquals(8, ins.days.size)
    }

    @Test
    fun theMonthEndProjectionFollowsThePaceSoFar() {
        val ins = run(listOf(bank()), listOf(txn("A", at(2025, 9, 1), "DEBIT", 800.0)))
        assertEquals(3000.0, ins.projectedMonthEnd!!, 0.001)
    }

    @Test
    fun aMessageWaitingForReviewChangesNothing() {
        val txns = listOf(
            txn("A", at(2025, 9, 2), "DEBIT", 100.0, "SWIGGY"),
            txn("A", at(2025, 9, 3), "DEBIT", 9999.0, "MYSTERY", review = true)
        )
        val ins = run(listOf(bank()), txns)
        assertEquals(100.0, ins.spendThisMonth, 0.001)
        assertEquals(listOf("swiggy"), ins.topPayees.map { it.payee.key })
    }

    @Test
    fun theBiggestPaymentOfTheMonthIsPickedOut() {
        val txns = listOf(
            txn("A", at(2025, 9, 2), "DEBIT", 100.0),
            txn("A", at(2025, 9, 3), "DEBIT", 4200.0),
            txn("A", at(2025, 8, 3), "DEBIT", 90000.0)
        )
        assertEquals(4200.0, run(listOf(bank()), txns).biggest?.amount)
    }

    @Test
    fun noTransactionsMeansAnEmptyResultAndNoCrash() {
        val ins = run(listOf(bank()), emptyList())
        assertFalse(ins.hasData)
        assertEquals(InsightData.EMPTY, ins)
    }

    @Test
    fun aStatementOrBalanceMessageIsNotSpending() {
        val txns = listOf(
            txn("C", at(2025, 9, 2), "CARD_STATEMENT", 25000.0),
            txn("A", at(2025, 9, 3), "BALANCE", 7000.0),
            txn("A", at(2025, 9, 4), "DEBIT", 100.0)
        )
        assertEquals(100.0, run(listOf(bank(), card()), txns).spendThisMonth, 0.001)
    }
}
