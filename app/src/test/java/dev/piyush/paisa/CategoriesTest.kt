package dev.piyush.paisa

import dev.piyush.paisa.data.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

/**
 * Categories are resolved when read: a row's own choice, then its payee's rule,
 * then nothing. And whatever they say, the category rows must add up to the
 * same month figure the home screen shows.
 */
class CategoriesTest {

    private var nextId = 1L

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12): Long =
        Calendar.getInstance().apply { clear(); set(year, month - 1, day, hour, 0, 0) }.timeInMillis

    /** 8 September 2025. */
    private val now = at(2025, 9, 8)

    private fun bank(id: String = "A") = Account(id, id, "1111", TYPE_BANK, id)
    private fun card(id: String = "C") = Account(id, id, "2222", TYPE_CARD, id, creditLimit = 100000.0)

    private fun txn(
        acc: String, ts: Long, kind: String, amt: Double,
        party: String? = null, categoryId: Long? = null
    ) = Txn(
        id = nextId++, smsKey = "k$nextId", accountId = acc, ts = ts, kind = kind,
        amount = amt, party = party, ruleId = "T", statedBalance = null,
        availableLimit = null, currency = "INR", confidence = 1.0,
        needsReview = false, sender = "S", body = "b", categoryId = categoryId
    )

    private val FOOD = 1L
    private val RENT = 2L

    private fun keyOf(t: Txn) = Payees.of(t)!!.key

    // ---------------------------------------------------------------- resolving

    @Test
    fun aRowsOwnCategoryBeatsItsPayeesRule() {
        val t = txn("A", now, "DEBIT", 100.0, "SWIGGY", categoryId = RENT)
        val r = CategoryResolver(mapOf(keyOf(t) to FOOD), PayeeCache())
        assertEquals(RENT, r.of(t))
    }

    @Test
    fun aPayeeRuleCoversEveryRowFromThatPayee() {
        val a = txn("A", at(2025, 7, 1), "DEBIT", 100.0, "SWIGGY")
        val b = txn("C", now, "CARD_SPEND", 250.0, "Swiggy Ltd")
        val r = CategoryResolver(mapOf(keyOf(a) to FOOD), PayeeCache())
        assertEquals(FOOD, r.of(a))
        assertEquals(FOOD, r.of(b))
    }

    @Test
    fun uncategorisedOnTheRowOptsOutOfThePayeeRule() {
        val t = txn("A", now, "DEBIT", 100.0, "SWIGGY", categoryId = TxnFilter.UNCATEGORIZED)
        val r = CategoryResolver(mapOf(keyOf(t) to FOOD), PayeeCache())
        assertNull(r.of(t))
    }

    @Test
    fun onlySpendingCarriesACategory() {
        val credit = txn("A", now, "CREDIT", 100.0, "SWIGGY", categoryId = FOOD)
        val payment = txn("C", now, "CARD_PAYMENT", 100.0, "SWIGGY")
        val r = CategoryResolver(mapOf(keyOf(payment) to FOOD), PayeeCache())
        assertNull(r.of(credit))
        assertNull(r.of(payment))
    }

    @Test
    fun noRuleAndNoChoiceIsUncategorised() {
        val t = txn("A", now, "DEBIT", 100.0, "SWIGGY")
        assertNull(CategoryResolver(emptyMap(), PayeeCache()).of(t))
    }

    // ---------------------------------------------------------------- totals

    @Test
    fun categoryRowsAddUpToTheMonthFigureWithTransfersAndBillsLeftOut() {
        val swiggy = txn("C", at(2025, 9, 2), "CARD_SPEND", 500.0, "SWIGGY")
        val rent = txn("A", at(2025, 9, 1), "DEBIT", 20000.0, "LANDLORD", categoryId = RENT)
        val loose = txn("A", at(2025, 9, 3), "DEBIT", 300.0, "SOMEONE")
        // The bank debit paying the card bill must not be counted, in any category.
        val billPayment = txn("C", at(2025, 9, 5), "CARD_PAYMENT", 500.0)
        val billDebit = txn("A", at(2025, 9, 5), "DEBIT", 500.0, "HDFC CARD PAYMENT", categoryId = FOOD)
        val all = listOf(swiggy, rent, loose, billPayment, billDebit).sortedBy { it.ts }
        val accounts = listOf(bank(), card())
        val resolver = CategoryResolver(mapOf(keyOf(swiggy) to FOOD), PayeeCache())

        val ins = Insights.compute(accounts, all, now, PayeeCache(), resolver)

        assertEquals(ins.spendThisMonth, ins.byCategory.sumOf { it.total }, 0.001)
        assertEquals(
            Insights.spendInPeriod(all, accounts, Insights.monthStart(now)),
            ins.byCategory.sumOf { it.total }, 0.001
        )
        assertEquals(500.0, ins.byCategory.single { it.categoryId == FOOD }.total, 0.001)
        assertEquals(20000.0, ins.byCategory.single { it.categoryId == RENT }.total, 0.001)
        assertEquals(300.0, ins.byCategory.single { it.categoryId == null }.total, 0.001)
        assertEquals(RENT, ins.byCategory.first().categoryId)
        assertEquals(20500.0 / 20800.0, ins.categoryCoverage, 0.0001)
        assertTrue(ins.anyCategorised)
    }

    @Test
    fun withoutAResolverNothingAboutCategoriesIsReported() {
        val ins = Insights.compute(
            listOf(bank()), listOf(txn("A", now, "DEBIT", 100.0, "SWIGGY")), now, PayeeCache()
        )
        assertTrue(ins.byCategory.isEmpty())
        assertFalse(ins.anyCategorised)
    }

    @Test
    fun moversCompareTheSameDaysOfLastMonth() {
        val rows = listOf(
            txn("A", at(2025, 8, 3), "DEBIT", 400.0, categoryId = FOOD),
            // After day 8 of August: outside the comparison window.
            txn("A", at(2025, 8, 20), "DEBIT", 9000.0, categoryId = FOOD),
            txn("A", at(2025, 9, 4), "DEBIT", 1000.0, categoryId = FOOD),
            txn("A", at(2025, 8, 2), "DEBIT", 200.0, categoryId = RENT)
        ).sortedBy { it.ts }
        val ins = Insights.compute(listOf(bank()), rows, now, PayeeCache(),
            CategoryResolver(emptyMap(), PayeeCache()))

        val food = ins.categoryMovers.single { it.categoryId == FOOD }
        assertEquals(1000.0, food.now, 0.001)
        assertEquals(400.0, food.before, 0.001)
        assertEquals(600.0, food.delta, 0.001)
        val rent = ins.categoryMovers.single { it.categoryId == RENT }
        assertEquals(-200.0, rent.delta, 0.001)
        // Biggest move first.
        assertEquals(FOOD, ins.categoryMovers.first().categoryId)
    }

    // ---------------------------------------------------------------- drill-down

    @Test
    fun detailGivesSixMonthsAndTheTopPayeesThisMonth() {
        val rows = listOf(
            txn("A", at(2025, 3, 10), "DEBIT", 50.0, "SWIGGY"),   // before the six months
            txn("A", at(2025, 4, 10), "DEBIT", 100.0, "SWIGGY"),
            txn("A", at(2025, 9, 2), "DEBIT", 300.0, "ZOMATO"),
            txn("A", at(2025, 9, 3), "DEBIT", 200.0, "SWIGGY"),
            txn("A", at(2025, 9, 4), "DEBIT", 999.0, "LANDLORD")
        ).sortedBy { it.ts }
        val cache = PayeeCache()
        val rules = mapOf(keyOf(rows[0]) to FOOD, keyOf(rows[2]) to FOOD)
        val d = Categories.detail(FOOD, listOf(bank()), rows, now, CategoryResolver(rules, cache), cache)

        assertEquals(6, d.months.size)
        assertEquals(Insights.addMonths(Insights.monthStart(now), -5), d.months.first().start)
        assertEquals(100.0, d.months.first().spend, 0.001)
        assertEquals(500.0, d.months.last().spend, 0.001)
        assertEquals(500.0, d.totalThisMonth, 0.001)
        assertEquals(2, d.countThisMonth)
        assertEquals(listOf(300.0, 200.0), d.topPayees.map { it.total })
    }

    @Test
    fun detailForUncategorisedListsWhatHasNoCategory() {
        val rows = listOf(
            txn("A", at(2025, 9, 2), "DEBIT", 300.0, "ZOMATO", categoryId = FOOD),
            txn("A", at(2025, 9, 3), "DEBIT", 70.0, "CHAIWALA")
        )
        val cache = PayeeCache()
        val d = Categories.detail(null, listOf(bank()), rows, now, CategoryResolver(emptyMap(), cache), cache)
        assertEquals(70.0, d.totalThisMonth, 0.001)
        assertEquals(1, d.countThisMonth)
    }
}
