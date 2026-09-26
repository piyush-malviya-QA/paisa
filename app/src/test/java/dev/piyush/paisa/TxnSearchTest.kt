package dev.piyush.paisa

import dev.piyush.paisa.data.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

/** The Activity list's search and filters, over the whole history. */
class TxnSearchTest {

    private var nextId = 1L

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12): Long =
        Calendar.getInstance().apply { clear(); set(year, month - 1, day, hour, 0, 0) }.timeInMillis

    private val bank = Account("HDFC:1111", "HDFC", "1111", TYPE_BANK, "HDFC Savings")
    private val debitCard = Account("HDFC:9999", "HDFC", "9999", TYPE_BANK, "HDFC Debit", linkedTo = "HDFC:1111")
    private val kotak = Account("KOTAK:2222", "KOTAK", "2222", TYPE_BANK, "Kotak")
    private val accounts = listOf(bank, debitCard, kotak)

    private fun txn(
        acc: String, ts: Long, kind: String, amt: Double, party: String? = null,
        body: String = "Rs.$amt debited ref 4501234567", review: Boolean = false, categoryId: Long? = null
    ) = Txn(
        id = nextId++, smsKey = "k$nextId", accountId = acc, ts = ts, kind = kind,
        amount = amt, party = party, ruleId = "T", statedBalance = null,
        availableLimit = null, currency = "INR", confidence = 1.0,
        needsReview = review, sender = "S", body = body, categoryId = categoryId
    )

    private val swiggy = txn("HDFC:1111", at(2023, 1, 5), "DEBIT", 450.0, "SWIGGY")
    private val salary = txn("KOTAK:2222", at(2025, 9, 1), "CREDIT", 90000.0, "ACME CORP")
    private val atm = txn("HDFC:9999", at(2025, 9, 3), "DEBIT", 2000.0, "ATM WDL")
    private val stmt = txn("HDFC:1111", at(2025, 9, 4), "CARD_STATEMENT", 5000.0)
    private val rent = txn("KOTAK:2222", at(2025, 8, 1), "DEBIT", 20000.0, "LANDLORD", categoryId = 7L)
    private val pending = txn("HDFC:1111", at(2025, 9, 5), "DEBIT", 450.0, "SWIGGY", review = true)
    private val all = listOf(swiggy, rent, salary, atm, stmt, pending)

    private fun run(f: TxnFilter, rules: Map<String, Long> = emptyMap()): List<Txn> {
        val cache = PayeeCache()
        return TxnSearch.apply(all, f, accounts, CategoryResolver(rules, cache), cache, mapOf(7L to "Rent"))
    }

    @Test
    fun theEmptyFilterIsTheWholeHistoryNewestFirstWithoutReviewRows() {
        val out = run(TxnFilter())
        assertEquals(listOf(stmt, atm, salary, rent, swiggy).map { it.id }, out.map { it.id })
    }

    @Test
    fun textFindsAPayeeFromYearsAgo() {
        assertEquals(listOf(swiggy.id), run(TxnFilter(query = "swig")).map { it.id })
    }

    @Test
    fun textFindsTheAccountNameAndTheCategoryName() {
        assertEquals(listOf(salary.id, rent.id), run(TxnFilter(query = "kotak")).map { it.id })
        assertEquals(listOf(rent.id), run(TxnFilter(query = "rent")).map { it.id })
    }

    @Test
    fun anAmountMatchesTheAmountNotDigitsInsideAMessage() {
        // "450" also sits inside every body's reference number; only the 450 spend counts.
        assertEquals(listOf(swiggy.id), run(TxnFilter(query = "450")).map { it.id })
        assertEquals(listOf(rent.id), run(TxnFilter(query = "₹20,000")).map { it.id })
    }

    @Test
    fun theAccountFilterIncludesItsDebitCard() {
        val out = run(TxnFilter(accountId = "HDFC:1111")).map { it.id }
        assertEquals(listOf(stmt.id, atm.id, swiggy.id), out)
    }

    @Test
    fun dateBoundsAreFromInclusiveToExclusive() {
        val out = run(TxnFilter(fromTs = at(2025, 9, 1, 0), toTs = at(2025, 9, 4, 0))).map { it.id }
        assertEquals(listOf(atm.id, salary.id), out)
    }

    @Test
    fun amountBounds() {
        val out = run(TxnFilter(minAmount = 1000.0, maxAmount = 20000.0)).map { it.id }
        assertEquals(listOf(stmt.id, atm.id, rent.id), out)
    }

    @Test
    fun kindGroups() {
        assertEquals(listOf(salary.id), run(TxnFilter(kinds = setOf(KindGroup.RECEIVED))).map { it.id })
        assertEquals(listOf(stmt.id), run(TxnFilter(kinds = setOf(KindGroup.OTHER))).map { it.id })
        assertEquals(
            listOf(atm.id, rent.id, swiggy.id),
            run(TxnFilter(kinds = setOf(KindGroup.SPENT))).map { it.id }
        )
    }

    @Test
    fun categoryAndUncategorisedFilters() {
        val rules = mapOf(Payees.of(swiggy)!!.key to 3L)
        assertEquals(listOf(swiggy.id), run(TxnFilter(categoryId = 3L), rules).map { it.id })
        // Only spends can be uncategorised; the salary and the statement never show.
        assertEquals(
            listOf(atm.id),
            run(TxnFilter(categoryId = TxnFilter.UNCATEGORIZED), rules).map { it.id }
        )
    }

    @Test
    fun sectionsGroupByDayAndTotalTheSpending() {
        val s = TxnSearch.sections(run(TxnFilter()))
        assertEquals(5, s.count)
        assertEquals(5, s.days.size)
        assertEquals(22450.0, s.spent, 0.001)
        assertEquals(90000.0, s.received, 0.001)
        assertFalse(s.loading)
    }

    @Test
    fun emptyAndRefinements() {
        assertTrue(TxnFilter().isEmpty)
        assertFalse(TxnFilter(accountId = "x").isEmpty)
        assertFalse(TxnFilter(accountId = "x").hasRefinements)
        assertTrue(TxnFilter(accountId = "x", minAmount = 1.0).hasRefinements)
    }
}
