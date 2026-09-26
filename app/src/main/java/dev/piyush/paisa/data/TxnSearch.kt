package dev.piyush.paisa.data

/** The three ways the Activity filter splits transactions by kind. */
enum class KindGroup(val label: String) {
    SPENT("Spent"),
    RECEIVED("Received"),
    /** Card payments, refunds, statements and balance notices. */
    OTHER("Card & other");

    companion object {
        fun of(kind: String): KindGroup = when {
            Insights.isSpend(kind) -> SPENT
            Insights.isIncome(kind) -> RECEIVED
            else -> OTHER
        }
    }
}

/**
 * Everything the Activity screen can narrow its list by. The empty filter is the
 * whole history. [categoryId] takes [UNCATEGORIZED] to mean "spends with no
 * category", which a plain null cannot say because null means "any".
 */
data class TxnFilter(
    val query: String = "",
    val accountId: String? = null,
    val categoryId: Long? = null,
    val kinds: Set<KindGroup> = emptySet(),
    val fromTs: Long? = null,
    /** Exclusive. */
    val toTs: Long? = null,
    val minAmount: Double? = null,
    val maxAmount: Double? = null
) {
    val isEmpty: Boolean get() = this == TxnFilter()

    /** Anything beyond the account chip, which has its own row on screen. */
    val hasRefinements: Boolean get() = copy(accountId = null) != TxnFilter()

    companion object {
        const val UNCATEGORIZED = -1L
    }
}

/** One day of the Activity list, with what went out that day. */
data class DaySection(val day: Long, val rows: List<Txn>, val spent: Double)

/** The Activity list as the screen draws it. */
data class ActivityState(
    val days: List<DaySection> = emptyList(),
    val count: Int = 0,
    val spent: Double = 0.0,
    val received: Double = 0.0,
    /** The first day of each month that has anything in it, newest first. */
    val months: List<Long> = emptyList(),
    val loading: Boolean = true
)

/**
 * The Activity list's search and filters. Pure, and run over the whole history
 * already held in memory, so an old transaction is as findable as today's.
 */
object TxnSearch {

    private val AMOUNT = Regex("""^[₹]?\s*\d[\d,]*(?:\.\d{1,2})?$""")

    /**
     * The rows [filter] keeps, newest first. Needs-review rows are never listed
     * here; they live on the Review screen.
     *
     * A text query that reads as an amount ("450", "1,200.50", "₹450") matches
     * the amount to the rupee, and nothing else - matching it against message
     * bodies would also hit every reference number and balance with those digits
     * in it. Any other text matches the payee, the account, the category name
     * and the message itself.
     */
    fun apply(
        txns: List<Txn>,
        filter: TxnFilter,
        accounts: List<Account>,
        resolver: CategoryResolver,
        cache: PayeeCache,
        categoryNames: Map<Long, String> = emptyMap()
    ): List<Txn> {
        // A debit card folds into the bank account it belongs to, the same rule
        // the account chips have always used.
        val effective = accounts.associate { it.id to (it.linkedTo ?: it.id) }
        val names = accounts.associate { it.id to it.name.lowercase() }

        val q = filter.query.trim().lowercase()
        val amountQuery = if (q.isNotEmpty() && AMOUNT.matches(q))
            q.replace("₹", "").replace(",", "").trim().toDoubleOrNull() else null

        return txns.asSequence()
            .filter { !it.needsReview }
            .filter { t ->
                filter.accountId == null || (effective[t.accountId] ?: t.accountId) == filter.accountId
            }
            .filter { t -> filter.fromTs == null || t.ts >= filter.fromTs }
            .filter { t -> filter.toTs == null || t.ts < filter.toTs }
            .filter { t -> filter.kinds.isEmpty() || KindGroup.of(t.kind) in filter.kinds }
            .filter { t -> filter.minAmount == null || (t.amount ?: 0.0) >= filter.minAmount }
            .filter { t -> filter.maxAmount == null || (t.amount ?: 0.0) <= filter.maxAmount }
            .filter { t ->
                when (val c = filter.categoryId) {
                    null -> true
                    TxnFilter.UNCATEGORIZED -> Insights.isSpend(t.kind) && resolver.of(t) == null
                    else -> resolver.of(t) == c
                }
            }
            .filter { t ->
                when {
                    q.isEmpty() -> true
                    amountQuery != null -> t.amount != null &&
                            kotlin.math.floor(t.amount) == kotlin.math.floor(amountQuery)
                    else -> textMatches(t, q, names, resolver, cache, categoryNames)
                }
            }
            .sortedByDescending { it.ts }
            .toList()
    }

    private fun textMatches(
        t: Txn,
        q: String,
        accountNames: Map<String, String>,
        resolver: CategoryResolver,
        cache: PayeeCache,
        categoryNames: Map<Long, String>
    ): Boolean {
        if (cache.of(t)?.name?.lowercase()?.contains(q) == true) return true
        if (t.party?.lowercase()?.contains(q) == true) return true
        if (accountNames[t.accountId]?.contains(q) == true) return true
        resolver.of(t)?.let { id -> if (categoryNames[id]?.lowercase()?.contains(q) == true) return true }
        return t.body.lowercase().contains(q)
    }

    /** Groups [rows] (newest first) into days and totals them for the screen. */
    fun sections(rows: List<Txn>): ActivityState {
        val days = rows.groupBy { Insights.startOfDay(it.ts) }
            .map { (day, list) ->
                DaySection(
                    day, list,
                    Balance.round2(list.filter { Insights.isSpend(it.kind) }.sumOf { it.amount ?: 0.0 })
                )
            }
            .sortedByDescending { it.day }
        return ActivityState(
            days = days,
            count = rows.size,
            spent = Balance.round2(rows.filter { Insights.isSpend(it.kind) }.sumOf { it.amount ?: 0.0 }),
            received = Balance.round2(rows.filter { Insights.isIncome(it.kind) }.sumOf { it.amount ?: 0.0 }),
            months = days.map { Insights.monthStart(it.day) }.distinct(),
            loading = false
        )
    }
}
