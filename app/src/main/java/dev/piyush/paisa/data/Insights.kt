package dev.piyush.paisa.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Everything the home screen shows that is not a balance.
 *
 * It lives in the data layer next to Portfolio for the same reason: it is plain
 * Kotlin with no Android in it, so every figure on the home screen can be tested
 * without a device, and there is one answer to "what did I spend this month".
 *
 * The two main axes are time and payee, both of which the stored messages
 * already carry. Categories are a third, optional one: the user sets them by
 * hand, the parser never guesses one, and they are resolved at read time by
 * [CategoryResolver] - so a figure here never depends on a category existing.
 */

/** One payee with what they took, or gave, over a period. */
data class PayeeTotal(val payee: Payee, val total: Double, val count: Int, val lastTs: Long)

/** The same payee in two months, so a rise or a fall can be shown. */
data class Movement(val payee: Payee, val now: Double, val before: Double) {
    val delta: Double get() = Balance.round2(now - before)
}

data class MonthPoint(val start: Long, val label: String, val spend: Double, val income: Double)

/** A payment that comes back every month: rent, an EMI, a subscription. */
data class Repeat(
    val payee: Payee,
    val typical: Double,
    val monthsSeen: Int,
    val lastTs: Long,
    val expectedDay: Int,
    val seenThisMonth: Boolean
)

data class InsightData(
    val hasData: Boolean = false,
    val daysOfHistory: Int = 0,
    val monthsWithData: Int = 0,
    /** Card bill payments that were left out of spending. See [Insights.cardBillIds]. */
    val internalTransfersExcluded: Int = 0,
    /** Share of this month's spending that names a payee. Keeps the charts honest. */
    val payeeCoverage: Double = 0.0,

    val spendThisMonth: Double = 0.0,
    val incomeThisMonth: Double = 0.0,
    val spendSameDaysLastMonth: Double = 0.0,
    val spendLastMonthFull: Double = 0.0,
    val hasLastMonth: Boolean = false,

    val daysThisMonth: Int = 30,
    val dayOfMonth: Int = 1,
    val cumulativeThis: List<Double> = emptyList(),
    val cumulativeLast: List<Double> = emptyList(),
    val months: List<MonthPoint> = emptyList(),

    val topPayees: List<PayeeTotal> = emptyList(),
    val concentrationShare: Double = 0.0,
    val movers: List<Movement> = emptyList(),
    val newPayees: List<PayeeTotal> = emptyList(),
    val repeats: List<Repeat> = emptyList(),
    val missedRepeats: List<Repeat> = emptyList(),

    val peopleTotal: Double = 0.0,
    val merchantTotal: Double = 0.0,
    val topSources: List<PayeeTotal> = emptyList(),

    val biggest: Txn? = null,
    val noSpendDays: Int = 0,
    val projectedMonthEnd: Double? = null,

    /** This month by category, uncategorised included as the null row. */
    val byCategory: List<CategoryTotal> = emptyList(),
    /** Share of this month's spending that has a category. */
    val categoryCoverage: Double = 0.0,
    val categoryMovers: List<CategoryMovement> = emptyList(),
    /** True once any counted spend in the window has a category at all. */
    val anyCategorised: Boolean = false
) {
    companion object { val EMPTY = InsightData() }
}

object Insights {

    /** Only this much history is scanned, so the rollup stays cheap. */
    private const val WINDOW_MONTHS = 13

    /** A card bill and the bank debit that paid it can be minutes or days apart. */
    private const val BILL_WINDOW_MS = 3L * 24 * 60 * 60 * 1000

    private const val DAY_MS = 24L * 60 * 60 * 1000

    private val monthFmt = SimpleDateFormat("MMM", Locale.getDefault())

    /** The app's one definition of money going out. */
    fun isSpend(kind: String): Boolean = kind == "DEBIT" || kind == "CARD_SPEND"

    /**
     * Money spent from [fromTs] to now: needs-review rows, credit card bill payments
     * and transfers between the user's own accounts excluded, same as the home
     * screen's own month figure. Shared so the budget check running off the UI thread
     * in [Repo.ingest] never disagrees with what the app shows.
     *
     * Pairing runs over every transaction before the period filter, not after. A
     * transfer sent on the 30th and received on the 1st has its two halves in
     * different months, and filtering first would leave each month holding one half
     * with nothing to cancel it.
     */
    fun spendInPeriod(txns: List<Txn>, accounts: List<Account>, fromTs: Long): Double {
        val real = txns.filter { !it.needsReview }
        val ex = exclusions(real, accounts)
        val spent = real
            .filter { it.ts >= fromTs && it.amount != null && isSpend(it.kind) && it.id !in ex.spendIds }
            .sumOf { it.amount ?: 0.0 }
        return Balance.round2(spent)
    }

    /** Money arriving. A card payment or refund is an internal move, not income. */
    fun isIncome(kind: String): Boolean = kind == "CREDIT"

    // ------------------------------------------------------------ time helpers

    // One Calendar per worker thread, reused across calls. compute() runs on
    // Dispatchers.Default and calls the helpers below once per transaction and
    // per day bucket, so a fresh Calendar.getInstance() each time was thousands
    // of throwaway allocations per rollup. Every caller reads a primitive out
    // immediately, so nothing holds a reference to the shared instance.
    private val scratch = ThreadLocal.withInitial { Calendar.getInstance() }

    private fun cal(ts: Long): Calendar =
        scratch.get()!!.apply { timeInMillis = ts }

    fun startOfDay(ts: Long): Long = cal(ts).apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun monthStart(ts: Long): Long = cal(startOfDay(ts))
        .apply { set(Calendar.DAY_OF_MONTH, 1) }.timeInMillis

    /** Monday, so "this week" lines up with how a pay cycle or a bill week is usually meant. */
    fun weekStart(ts: Long): Long = cal(startOfDay(ts)).apply {
        firstDayOfWeek = Calendar.MONDAY
        while (get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) add(Calendar.DAY_OF_MONTH, -1)
    }.timeInMillis

    fun addMonths(monthStartTs: Long, n: Int): Long =
        cal(monthStartTs).apply { add(Calendar.MONTH, n) }.timeInMillis

    fun dayOfMonth(ts: Long): Int = cal(ts).get(Calendar.DAY_OF_MONTH)

    fun daysInMonth(monthStartTs: Long): Int =
        cal(monthStartTs).getActualMaximum(Calendar.DAY_OF_MONTH)

    internal fun monthLabel(monthStartTs: Long): String = monthFmt.format(Date(monthStartTs))

    // ------------------------------------------------------- the card bill fix

    /**
     * Ids of bank debits that only settle a credit card bill.
     *
     * Paying a card bill produces two messages: a DEBIT from the bank and a
     * CARD_PAYMENT on the card. The purchases the bill covers were already
     * counted as CARD_SPEND, so adding the bank debit counts the same money a
     * second time. Each card payment claims at most one bank debit of the same
     * amount within three days, and that debit stops counting as spending.
     *
     * [txns] must be sorted by ts ascending.
     */
    fun cardBillIds(txns: List<Txn>, accounts: List<Account>): Set<Long> {
        val cardIds = accounts.filter { it.type == TYPE_CARD }.map { it.id }.toSet()
        if (cardIds.isEmpty()) return emptySet()

        val payments = txns.filter {
            it.kind == "CARD_PAYMENT" && it.amount != null && it.accountId in cardIds
        }
        if (payments.isEmpty()) return emptySet()

        val debits = txns.filter {
            it.kind == "DEBIT" && it.amount != null && it.accountId !in cardIds
        }
        if (debits.isEmpty()) return emptySet()

        val claimed = HashSet<Long>()
        for (p in payments) {
            val amt = p.amount ?: continue
            val match = debits
                .filter {
                    it.id !in claimed &&
                            kotlin.math.abs((it.amount ?: 0.0) - amt) <= 1.0 &&
                            kotlin.math.abs(it.ts - p.ts) <= BILL_WINDOW_MS
                }
                .minByOrNull { kotlin.math.abs(it.ts - p.ts) }
            if (match != null) claimed.add(match.id)
        }
        return claimed
    }

    // -------------------------------------------------- moving your own money

    /**
     * What to leave out of the spending and income figures, and why there are two
     * sets rather than one: a card bill only ever removes a debit, while a transfer
     * between your own accounts has to remove both halves or the month shows income
     * that never arrived from anywhere.
     */
    data class Exclusions(
        val spendIds: Set<Long> = emptySet(),
        val incomeIds: Set<Long> = emptySet(),
        val pairCount: Int = 0
    )

    /**
     * Sending money from your own bank account to your own account at another bank
     * is not spending, and it is not income when it lands - it is the same money,
     * seen twice. Both balances still move; only the totals ignore it.
     *
     * Paired on the UTR alone, which both banks print. Amount and time are not
     * enough: a payment to a friend and an unrelated salary credit of the same value
     * the same week would cancel each other out, hiding a real expense AND real
     * income. Matching the reference is the only way to know it is one transfer.
     *
     * A transfer to somebody else has no counterpart here at all - their bank's SMS
     * arrives on their phone - so nothing pairs and it counts as spending, which is
     * what it is.
     *
     * [txns] must be sorted by ts ascending and already free of excluded rows, as
     * PaisaDao.allAsc gives it.
     */
    fun internalTransferIds(txns: List<Txn>, accounts: List<Account>): Exclusions {
        val outRules = dev.piyush.paisa.parse.BankParser.transferOutRuleIds
        val inRules = dev.piyush.paisa.parse.BankParser.transferInRuleIds
        val known = accounts.map { it.id }.toSet()

        fun legs(rules: Set<String>) = txns.filter {
            it.ruleId in rules && !it.needsReview &&
                    it.transferRef != null && it.accountId in known
        }

        val outs = legs(outRules)
        if (outs.isEmpty()) return Exclusions()
        val insByRef = legs(inRules).groupBy { it.transferRef }
        if (insByRef.isEmpty()) return Exclusions()

        val spend = HashSet<Long>()
        val income = HashSet<Long>()
        for (out in outs) {
            val match = insByRef[out.transferRef]
                // The receiving account has to be a different one, or a reversal
                // landing back where it came from would cancel the original.
                ?.firstOrNull { it.id !in income && it.accountId != out.accountId }
                ?: continue
            spend.add(out.id)
            income.add(match.id)
        }
        return Exclusions(spend, income, spend.size)
    }

    /** Both reasons a transaction is left out of the totals, in one place. */
    fun exclusions(txns: List<Txn>, accounts: List<Account>): Exclusions {
        val transfers = internalTransferIds(txns, accounts)
        val bills = cardBillIds(txns, accounts)
        return Exclusions(
            spendIds = transfers.spendIds + bills,
            incomeIds = transfers.incomeIds,
            // Both kinds are money moving between the user's own accounts, which is
            // what the count reports.
            pairCount = transfers.pairCount + bills.size
        )
    }

    // ------------------------------------------------------------- the rollup

    /**
     * [txns] must be every non-excluded transaction, sorted by ts ascending, as
     * PaisaDao.allAsc gives it. [cache] is held by the caller so a payee is only
     * worked out once per row.
     */
    fun compute(
        accounts: List<Account>,
        txns: List<Txn>,
        now: Long,
        cache: PayeeCache,
        categories: CategoryResolver? = null
    ): InsightData {
        val thisMonth = monthStart(now)
        val window = addMonths(thisMonth, -(WINDOW_MONTHS - 1))
        val usable = txns.filter { !it.needsReview && it.amount != null && it.ts >= window }
        if (usable.isEmpty()) return InsightData.EMPTY

        val ex = exclusions(usable, accounts)
        val spends = usable.filter { isSpend(it.kind) && it.id !in ex.spendIds }
        // Income drops its half too. A card bill never produces one, but the receiving
        // side of your own transfer does, and counting it would invent income.
        val incomes = usable.filter { isIncome(it.kind) && it.id !in ex.incomeIds }

        val today = startOfDay(now)
        val firstDay = startOfDay(usable.first().ts)
        val daysOfHistory = ((today - firstDay) / DAY_MS).toInt() + 1
        val monthsWithData = usable.map { monthStart(it.ts) }.distinct().size

        val lastMonth = addMonths(thisMonth, -1)
        val dom = dayOfMonth(now)
        val daysThis = daysInMonth(thisMonth)

        val spendThis = spends.filter { it.ts >= thisMonth }
        val spendLast = spends.filter { it.ts in lastMonth until thisMonth }
        val spendThisTotal = sum(spendThis)
        val spendLastFull = sum(spendLast)
        val spendLastSameDays = sum(spendLast.filter { dayOfMonth(it.ts) <= dom })
        val incomeThisTotal = sum(incomes.filter { it.ts >= thisMonth })

        // ------------------------------------------------------------- curves
        val cumThis = runningByDay(spendThis, dom)
        val cumLast = runningByDay(spendLast, daysInMonth(lastMonth))

        val months = buildList {
            var m = maxOf(monthStart(firstDay), addMonths(thisMonth, -5))
            while (m <= thisMonth) {
                val next = addMonths(m, 1)
                add(
                    MonthPoint(
                        start = m,
                        label = monthLabel(m),
                        spend = sum(spends.filter { it.ts in m until next }),
                        income = sum(incomes.filter { it.ts in m until next })
                    )
                )
                m = next
            }
        }

        val byDay = spends.groupBy { startOfDay(it.ts) }

        val noSpendFrom = maxOf(thisMonth, firstDay)
        var noSpend = 0
        var d = noSpendFrom
        while (d <= today) {
            if (byDay[d].orEmpty().isEmpty()) noSpend++
            d += DAY_MS
        }

        val projected = if (dom >= 5 && spendThisTotal > 0)
            Balance.round2(spendThisTotal / dom * daysThis) else null

        // ------------------------------------------------------------- payees
        val thisByPayee = totals(spendThis, cache)
        val lastByPayee = totals(spendLast, cache)
        val top = thisByPayee.sortedByDescending { it.total }
        val named = top.sumOf { it.total }
        val coverage = if (spendThisTotal > 0) named / spendThisTotal else 0.0
        val concentration =
            if (spendThisTotal > 0) top.take(5).sumOf { it.total } / spendThisTotal else 0.0

        val lastMap = lastByPayee.associateBy { it.payee.key }
        val thisMap = top.associateBy { it.payee.key }
        val movers = (thisMap.keys + lastMap.keys).map { k ->
            val p = thisMap[k]?.payee ?: lastMap.getValue(k).payee
            Movement(p, thisMap[k]?.total ?: 0.0, lastMap[k]?.total ?: 0.0)
        }.filter { kotlin.math.abs(it.delta) >= 1.0 }
            .sortedByDescending { kotlin.math.abs(it.delta) }
            .take(5)

        val seenBefore = spends.filter { it.ts < thisMonth }
            .mapNotNull { cache.of(it)?.key }.toHashSet()
        val newPayees = top.filter { it.payee.key !in seenBefore }.take(4)

        val people = top.filter { it.payee.kind == PayeeKind.PERSON }.sumOf { it.total }
        val shops = top.filter { it.payee.kind == PayeeKind.MERCHANT }.sumOf { it.total }

        val sources = totals(incomes.filter { it.ts >= thisMonth }, cache)
            .sortedByDescending { it.total }.take(4)

        val repeats = repeats(spends, cache, thisMonth)
        val missed = repeats.filter { !it.seenThisMonth && it.expectedDay <= dom }

        // ---------------------------------------------------------- categories
        val byCategory = categories?.let { Categories.breakdown(spendThis, it) }.orEmpty()
        val categorised = byCategory.filter { it.categoryId != null }.sumOf { it.total }
        val catMovers = categories?.let {
            Categories.movers(spendThis, spendLast.filter { t -> dayOfMonth(t.ts) <= dom }, it)
        }.orEmpty()
        val anyCategorised = categories != null && spends.any { categories.of(it) != null }

        return InsightData(
            hasData = true,
            daysOfHistory = daysOfHistory,
            monthsWithData = monthsWithData,
            internalTransfersExcluded = ex.pairCount,
            payeeCoverage = coverage,
            spendThisMonth = Balance.round2(spendThisTotal),
            incomeThisMonth = Balance.round2(incomeThisTotal),
            spendSameDaysLastMonth = Balance.round2(spendLastSameDays),
            spendLastMonthFull = Balance.round2(spendLastFull),
            hasLastMonth = spendLast.isNotEmpty(),
            daysThisMonth = daysThis,
            dayOfMonth = dom,
            cumulativeThis = cumThis,
            cumulativeLast = cumLast,
            months = months,
            topPayees = top.take(5),
            concentrationShare = concentration,
            movers = movers,
            newPayees = newPayees,
            repeats = repeats,
            missedRepeats = missed,
            peopleTotal = Balance.round2(people),
            merchantTotal = Balance.round2(shops),
            topSources = sources,
            biggest = spendThis.maxByOrNull { it.amount ?: 0.0 },
            noSpendDays = noSpend,
            projectedMonthEnd = projected,
            byCategory = byCategory,
            categoryCoverage = if (spendThisTotal > 0) categorised / spendThisTotal else 0.0,
            categoryMovers = catMovers,
            anyCategorised = anyCategorised
        )
    }

    // ----------------------------------------------------------------- pieces

    internal fun sum(list: List<Txn>): Double = list.sumOf { it.amount ?: 0.0 }

    /** Running spend for day 1 up to [upto], so two months can be drawn together. */
    private fun runningByDay(list: List<Txn>, upto: Int): List<Double> {
        if (upto <= 0) return emptyList()
        val perDay = DoubleArray(upto)
        for (t in list) {
            val i = dayOfMonth(t.ts) - 1
            if (i in 0 until upto) perDay[i] += t.amount ?: 0.0
        }
        var run = 0.0
        return perDay.map { run += it; Balance.round2(run) }
    }

    internal fun totals(list: List<Txn>, cache: PayeeCache): List<PayeeTotal> {
        val acc = HashMap<String, MutableList<Txn>>()
        val name = HashMap<String, Payee>()
        for (t in list) {
            val p = cache.of(t) ?: continue
            acc.getOrPut(p.key) { mutableListOf() }.add(t)
            name[p.key] = p
        }
        return acc.map { (k, rows) ->
            PayeeTotal(
                payee = name.getValue(k),
                total = Balance.round2(sum(rows)),
                count = rows.size,
                lastTs = rows.maxOf { it.ts }
            )
        }
    }

    /**
     * Finds payments that come back every month, with no category to help.
     *
     * A payee qualifies when it appears in three or more different months, its
     * amounts stay within 15% of their middle value, and the gaps between them
     * sit near a month. That is enough to catch rent, an EMI and a subscription
     * without ever asking what the money was for.
     */
    private fun repeats(spends: List<Txn>, cache: PayeeCache, thisMonth: Long): List<Repeat> {
        val byPayee = HashMap<String, MutableList<Txn>>()
        val name = HashMap<String, Payee>()
        val from = addMonths(thisMonth, -5)
        for (t in spends) {
            if (t.ts < from) continue
            val p = cache.of(t) ?: continue
            byPayee.getOrPut(p.key) { mutableListOf() }.add(t)
            name[p.key] = p
        }

        val out = mutableListOf<Repeat>()
        for ((k, rowsRaw) in byPayee) {
            val rows = rowsRaw.sortedBy { it.ts }
            if (rows.size < 3) continue
            if (rows.map { monthStart(it.ts) }.distinct().size < 3) continue

            val amounts = rows.mapNotNull { it.amount }.sorted()
            val mid = median(amounts)
            if (mid <= 0.0) continue
            if (amounts.any { kotlin.math.abs(it - mid) / mid > 0.15 }) continue

            val gaps = rows.zipWithNext { a, b -> (b.ts - a.ts).toDouble() / DAY_MS }
            val gap = median(gaps.sorted())
            if (gap < 25 || gap > 35) continue

            out.add(
                Repeat(
                    payee = name.getValue(k),
                    typical = Balance.round2(mid),
                    monthsSeen = rows.map { monthStart(it.ts) }.distinct().size,
                    lastTs = rows.last().ts,
                    expectedDay = median(rows.map { dayOfMonth(it.ts).toDouble() }.sorted()).toInt(),
                    seenThisMonth = rows.any { it.ts >= thisMonth }
                )
            )
        }
        return out.sortedByDescending { it.typical }
    }

    /** [sorted] must already be in ascending order. */
    private fun median(sorted: List<Double>): Double {
        if (sorted.isEmpty()) return 0.0
        val n = sorted.size
        return if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2
    }
}
