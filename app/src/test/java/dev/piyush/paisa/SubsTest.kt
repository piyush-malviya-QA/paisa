package dev.piyush.paisa

import dev.piyush.paisa.data.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

/**
 * What a subscription costs, when it next comes out, and what to call it. The
 * clock is a parameter everywhere here, so every one of these runs on a plain JVM.
 */
class SubsTest {

    private fun at(y: Int, m: Int, d: Int, hour: Int = 9): Long =
        Calendar.getInstance().apply {
            set(y, m - 1, d, hour, 0, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun sub(
        payee: String = "NETFLIX",
        name: String? = null,
        amount: Double = 499.0,
        intervalMonths: Int = 1,
        startTs: Long = at(2026, 1, 5)
    ) = Subscription(
        id = 1, txnId = 1, payee = payee, name = name, amount = amount,
        intervalMonths = intervalMonths, startTs = startTs, createdTs = 0
    )

    @Test
    fun nextDueSkipsPastRenewalsUntilItIsInTheFuture() {
        val s = sub(startTs = at(2024, 1, 5), intervalMonths = 1)
        val now = at(2026, 3, 10)
        val next = Subs.nextDue(s, now)
        assertTrue("next due must be after now", next > now)
        // The very next one, not a year further on.
        assertTrue(next <= Insights.addMonths(now, 1))
    }

    @Test
    fun aYearlySubscriptionLandsOnTheSameDateNextYear() {
        val s = sub(startTs = at(2025, 6, 20), intervalMonths = 12)
        val next = Subs.nextDue(s, at(2026, 1, 1))
        val cal = Calendar.getInstance().apply { timeInMillis = next }
        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(Calendar.JUNE, cal.get(Calendar.MONTH))
        assertEquals(20, cal.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun daysUntilIgnoresTheTimeOfDay() {
        // Due at 23:00 tonight, asked at 01:00 this morning: that is today, not tomorrow.
        val s = sub(startTs = at(2026, 1, 5, hour = 23), intervalMonths = 1)
        val now = at(2026, 2, 5, hour = 1)
        assertEquals(0, Subs.daysUntil(s, now))
    }

    @Test
    fun aZeroIntervalDoesNotProduceAnInfiniteMonthlyTotal() {
        val s = sub(amount = 500.0, intervalMonths = 0)
        val monthly = Subs.monthlyEquivalent(s)
        assertFalse("a stored 0 interval must not divide by zero", monthly.isInfinite())
        assertEquals(500.0, monthly, 0.001)
    }

    @Test
    fun yearlySubscriptionContributesOneTwelfthPerMonth() {
        val s = sub(amount = 1200.0, intervalMonths = 12)
        assertEquals(100.0, Subs.monthlyEquivalent(s), 0.001)
        assertEquals(1200.0, Subs.yearlyTotal(listOf(s)), 0.001)
    }

    @Test
    fun theYearlyTotalIsTwelveTimesTheMonthlyOne() {
        val list = listOf(
            sub(amount = 129.0, intervalMonths = 1),
            sub(amount = 1499.0, intervalMonths = 12),
            sub(amount = 300.0, intervalMonths = 3)
        )
        assertEquals(Subs.monthlyTotal(list) * 12, Subs.yearlyTotal(list), 0.001)
    }

    @Test
    fun displayNameUsesTheTypedNameFirst() {
        val s = sub(payee = "PAYTM*SWIGGY 8842119", name = "Swiggy One")
        assertEquals("Swiggy One", Subs.displayName(s))
    }

    @Test
    fun displayNameCleansARawGatewayStringWhenNothingWasTyped() {
        val s = sub(payee = "PAYTM*SWIGGY 8842119", name = null)
        assertEquals("Swiggy", Subs.displayName(s))
    }

    @Test
    fun displayNameFallsBackToTheRawStringWhenPayeesRejectsIt() {
        // "card" is on the blocked list, so Payees returns null and the raw value stands.
        val s = sub(payee = "CARD", name = null)
        assertEquals("CARD", Subs.displayName(s))
    }

    @Test
    fun aBlankTypedNameDoesNotWinOverTheBankWording() {
        val s = sub(payee = "NETFLIX", name = "   ")
        assertEquals("Netflix", Subs.displayName(s))
    }

    @Test
    fun nextRenewalPicksTheSoonestNotTheCheapest() {
        val now = at(2026, 3, 1)
        val cheapAndFar = sub(amount = 99.0, startTs = at(2026, 2, 25), intervalMonths = 1)
        val dearAndSoon = sub(amount = 1499.0, startTs = at(2026, 2, 2), intervalMonths = 1)
        val next = Subs.nextRenewal(listOf(cheapAndFar, dearAndSoon), now)
        assertEquals(1499.0, next!!.amount, 0.001)
    }

    @Test
    fun theOtherFilterCatchesIntervalsTheChipsDoNotName() {
        val seven = sub(intervalMonths = 7)
        assertTrue(Subs.matches(seven, FreqFilter.OTHER))
        assertFalse(Subs.matches(seven, FreqFilter.MONTHLY))
        assertFalse(Subs.matches(seven, FreqFilter.QUARTERLY))
        assertFalse(Subs.matches(seven, FreqFilter.YEARLY))
        assertTrue(Subs.matches(seven, FreqFilter.ALL))
        assertTrue(Subs.hasOther(listOf(sub(intervalMonths = 1), seven)))
        assertFalse(Subs.hasOther(listOf(sub(intervalMonths = 1), sub(intervalMonths = 12))))
    }

    @Test
    fun namedIntervalsGetTheirOwnLabelAndSuffix() {
        assertEquals("Monthly", Subs.frequencyLabel(1))
        assertEquals("Quarterly", Subs.frequencyLabel(3))
        assertEquals("Yearly", Subs.frequencyLabel(12))
        assertEquals("Every 7 months", Subs.frequencyLabel(7))
        assertEquals("/MON", Subs.frequencySuffix(1))
        assertEquals("/YR", Subs.frequencySuffix(12))
    }
}
