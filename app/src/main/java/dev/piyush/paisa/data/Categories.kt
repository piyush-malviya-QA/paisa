package dev.piyush.paisa.data

/**
 * Which category a transaction is in, worked out when it is read.
 *
 * Nothing is written to a row when a payee gets a rule. The row's own
 * [Txn.categoryId] wins if the user set one; otherwise the payee's rule applies;
 * otherwise the row is uncategorised (null). That lets one rule re-label a
 * payee's whole history, and the next message from them, with no mass update -
 * the same read-time approach [Payees] takes to recover a payee.
 *
 * Only spends can carry a category. Money arriving, card payments and
 * statements are not "where it went", so they always resolve to null.
 */
class CategoryResolver(
    private val rules: Map<String, Long>,
    private val cache: PayeeCache
) {
    fun of(t: Txn): Long? {
        if (!Insights.isSpend(t.kind)) return null
        // UNCATEGORIZED on the row itself means "none, whatever the payee's rule
        // says" - how one payment is taken out of a rule that covers the rest.
        t.categoryId?.let { return if (it == TxnFilter.UNCATEGORIZED) null else it }
        if (rules.isEmpty()) return null
        val key = cache.of(t)?.key ?: return null
        return rules[key]
    }

    companion object {
        fun from(rules: List<PayeeCategory>, cache: PayeeCache) =
            CategoryResolver(rules.associate { it.payeeKey to it.categoryId }, cache)
    }
}

/** What one category (or uncategorised, when [categoryId] is null) took this month. */
data class CategoryTotal(val categoryId: Long?, val total: Double, val count: Int)

/** One category this month against the same days of last month. */
data class CategoryMovement(val categoryId: Long, val now: Double, val before: Double) {
    val delta: Double get() = Balance.round2(now - before)
}

/** Everything the drill-down screen shows for one category. */
data class CategoryDetail(
    val months: List<MonthPoint>,
    val topPayees: List<PayeeTotal>,
    val totalThisMonth: Double,
    val countThisMonth: Int
)

object Categories {

    /** The list a fresh install starts with. Renamed, added to or deleted freely after. */
    val DEFAULTS: List<Pair<String, String>> = listOf(
        "Food & dining" to "food",
        "Groceries" to "groceries",
        "Shopping" to "shopping",
        "Transport" to "transport",
        "Fuel" to "fuel",
        "Bills & utilities" to "bills",
        "Rent" to "rent",
        "EMI & loans" to "emi",
        "Entertainment" to "entertainment",
        "Health" to "health",
        "Travel" to "travel",
        "Education" to "education",
        "Investments" to "investments",
        "Family & friends" to "people",
        "Other" to "other"
    )

    /**
     * This month's spend by category, biggest first, with uncategorised as its own
     * row. [spendThis] must already be the counted spends (exclusions applied), so
     * the rows always add up to the home screen's month figure.
     */
    fun breakdown(spendThis: List<Txn>, resolver: CategoryResolver): List<CategoryTotal> =
        spendThis.groupBy { resolver.of(it) }
            .map { (id, rows) -> CategoryTotal(id, Balance.round2(Insights.sum(rows)), rows.size) }
            .filter { it.total > 0 }
            .sortedByDescending { it.total }

    /**
     * Categories that moved between the same stretch of two months. Day 10 of this
     * month is held against days 1-10 of last month, so a half-finished month is
     * never compared with a whole one.
     */
    fun movers(
        spendThis: List<Txn>,
        spendLastSameDays: List<Txn>,
        resolver: CategoryResolver
    ): List<CategoryMovement> {
        fun byCat(list: List<Txn>): Map<Long, Double> = list
            .mapNotNull { t -> resolver.of(t)?.let { it to (t.amount ?: 0.0) } }
            .groupBy({ it.first }, { it.second })
            .mapValues { Balance.round2(it.value.sum()) }

        val now = byCat(spendThis)
        val before = byCat(spendLastSameDays)
        return (now.keys + before.keys).map { id ->
            CategoryMovement(id, now[id] ?: 0.0, before[id] ?: 0.0)
        }.filter { kotlin.math.abs(it.delta) >= 1.0 }
            .sortedByDescending { kotlin.math.abs(it.delta) }
            .take(5)
    }

    /**
     * The drill-down for [categoryId] (null = uncategorised): six months of spend,
     * and who took the money this month. [txns] must be every non-excluded
     * transaction, sorted by ts ascending, as PaisaDao.allAsc gives it.
     */
    fun detail(
        categoryId: Long?,
        accounts: List<Account>,
        txns: List<Txn>,
        now: Long,
        resolver: CategoryResolver,
        cache: PayeeCache
    ): CategoryDetail {
        val thisMonth = Insights.monthStart(now)
        val from = Insights.addMonths(thisMonth, -5)
        val real = txns.filter { !it.needsReview && it.amount != null }
        val ex = Insights.exclusions(real, accounts)
        val inCat = real.filter {
            it.ts >= from && Insights.isSpend(it.kind) && it.id !in ex.spendIds &&
                    resolver.of(it) == categoryId
        }

        val months = buildList {
            var m = from
            while (m <= thisMonth) {
                val next = Insights.addMonths(m, 1)
                add(
                    MonthPoint(
                        start = m,
                        label = Insights.monthLabel(m),
                        spend = Balance.round2(Insights.sum(inCat.filter { it.ts in m until next })),
                        income = 0.0
                    )
                )
                m = next
            }
        }
        val thisRows = inCat.filter { it.ts >= thisMonth }
        return CategoryDetail(
            months = months,
            topPayees = Insights.totals(thisRows, cache).sortedByDescending { it.total }.take(6),
            totalThisMonth = Balance.round2(Insights.sum(thisRows)),
            countThisMonth = thisRows.size
        )
    }
}
