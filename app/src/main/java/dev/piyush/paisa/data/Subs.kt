package dev.piyush.paisa.data

/**
 * What a list of subscriptions adds up to, when the next one falls due, and what
 * each one should be called.
 *
 * All of it is arithmetic over stored rows, so none of it belongs in a composable.
 * Every function that needs the clock takes `now` as a parameter rather than
 * reading it: that is what lets these be tested on a plain JVM, the same way
 * [Insights] is.
 */
object Subs {

    /** Intervals the frequency chips name outright. Anything else is [FreqFilter.OTHER]. */
    private const val MONTHLY = 1
    private const val QUARTERLY = 3
    private const val YEARLY = 12

    /**
     * When this subscription next comes out of the account.
     *
     * Walks forward from the transaction it was marked from, an interval at a
     * time, until it lands past [now]. A subscription marked from a payment two
     * years ago still reports its next real renewal, not a date in 2024.
     */
    fun nextDue(s: Subscription, now: Long): Long {
        val step = s.intervalMonths.coerceAtLeast(1)
        var next = s.startTs
        while (next <= now) next = Insights.addMonths(next, step)
        return next
    }

    /**
     * Whole days from [now] until the next renewal, counted in calendar days
     * rather than 24-hour blocks — a renewal at 23:00 tonight is 0 days away,
     * not 1, because "due today" is what a person would say.
     */
    fun daysUntil(s: Subscription, now: Long): Int {
        val from = Insights.startOfDay(now)
        val to = Insights.startOfDay(nextDue(s, now))
        return ((to - from) / 86_400_000L).toInt()
    }

    /**
     * What one subscription costs per month.
     *
     * The floor on the interval is not paranoia: a row written by an older build
     * could hold 0, and dividing by it yields Infinity, which renders as a
     * garbage total across the whole screen.
     */
    fun monthlyEquivalent(s: Subscription): Double =
        s.amount / s.intervalMonths.coerceAtLeast(1)

    fun monthlyTotal(list: List<Subscription>): Double =
        list.sumOf { monthlyEquivalent(it) }

    fun yearlyTotal(list: List<Subscription>): Double = monthlyTotal(list) * 12

    /** The one falling due soonest, or null for an empty list. */
    fun nextRenewal(list: List<Subscription>, now: Long): Subscription? =
        list.minByOrNull { nextDue(it, now) }

    /**
     * What to call this subscription on screen.
     *
     * In order: what the user typed, then the cleaned-up form of what the bank
     * said, then the bank's raw string as a last resort. The middle step is why
     * a row stored before naming existed still reads "Swiggy" rather than
     * "PAYTM*SWIGGY 8842119" — the cleanup happens here, at read time, and never
     * rewrites the stored snapshot.
     */
    fun displayName(s: Subscription): String =
        s.name?.trim()?.ifBlank { null }
            ?: Payees.canonical(s.payee)?.name
            ?: s.payee

    fun frequencyLabel(intervalMonths: Int): String = when (intervalMonths.coerceAtLeast(1)) {
        MONTHLY -> "Monthly"
        QUARTERLY -> "Quarterly"
        YEARLY -> "Yearly"
        else -> "Every $intervalMonths months"
    }

    /** The short form that sits under an amount, so "₹129" reads as "₹129 per month". */
    fun frequencySuffix(intervalMonths: Int): String = when (intervalMonths.coerceAtLeast(1)) {
        MONTHLY -> "/MON"
        QUARTERLY -> "/QTR"
        YEARLY -> "/YR"
        else -> "/${intervalMonths}MO"
    }

    fun matches(s: Subscription, filter: FreqFilter): Boolean {
        val n = s.intervalMonths.coerceAtLeast(1)
        return when (filter) {
            FreqFilter.ALL -> true
            FreqFilter.MONTHLY -> n == MONTHLY
            FreqFilter.QUARTERLY -> n == QUARTERLY
            FreqFilter.YEARLY -> n == YEARLY
            FreqFilter.OTHER -> n != MONTHLY && n != QUARTERLY && n != YEARLY
        }
    }

    /** True when some row has an interval no named chip would catch. */
    fun hasOther(list: List<Subscription>): Boolean =
        list.any { matches(it, FreqFilter.OTHER) }
}

/**
 * The frequency chips above the list. [OTHER] exists because the mark dialog lets
 * a user type any interval, and a seven-monthly row must not become unreachable
 * just because no chip names it.
 */
enum class FreqFilter(val label: String) {
    ALL("All"),
    MONTHLY("Monthly"),
    QUARTERLY("Quarterly"),
    YEARLY("Yearly"),
    OTHER("Other")
}
