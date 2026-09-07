package dev.piyush.paisa

import dev.piyush.paisa.data.*
import org.junit.Assert.*
import org.junit.Test

/**
 * The account rollup is shared between the app and the home screen widget, so
 * these are the numbers both of them show.
 */
class PortfolioTest {

    private fun acc(
        id: String,
        type: String = TYPE_BANK,
        linkedTo: String? = null,
        hidden: Boolean = false,
        limit: Double? = null
    ) = Account(id, id.substringBefore(':'), "1111", type, id, creditLimit = limit,
        linkedTo = linkedTo, hidden = hidden)

    private fun txn(acc: String, ts: Long, kind: String, amt: Double, bal: Double? = null) =
        Txn(smsKey = "$acc$ts", accountId = acc, ts = ts, kind = kind, amount = amt,
            party = null, ruleId = "T", statedBalance = bal, availableLimit = null,
            currency = "INR", confidence = 1.0, needsReview = false, sender = "S", body = "b")

    @Test
    fun totalAddsUpEveryBankAccount() {
        val a = acc("A"); val b = acc("B")
        val p = Portfolio.compute(
            listOf(a, b),
            listOf(txn("A", 1, "CREDIT", 10.0, bal = 1000.0), txn("B", 1, "CREDIT", 10.0, bal = 500.0)),
            emptyList()
        )
        assertEquals(2, p.banks.size)
        assertEquals(1500.0, p.totalInBanks, 0.001)
        assertFalse(p.anyBankUnknown)
    }

    @Test
    fun anAccountWithNoBalanceIsFlaggedAndLeftOutOfTheTotal() {
        val a = acc("A"); val b = acc("B")
        val p = Portfolio.compute(
            listOf(a, b),
            listOf(txn("A", 1, "CREDIT", 10.0, bal = 1000.0), txn("B", 1, "DEBIT", 10.0)),
            emptyList()
        )
        assertTrue(p.anyBankUnknown)
        assertEquals(1000.0, p.totalInBanks, 0.001)
    }

    @Test
    fun aDebitCardSpendsFromItsParentAndNeverShowsAsItsOwnRow() {
        val bank = acc("A")
        val debitCard = acc("A-CARD", linkedTo = "A")
        val p = Portfolio.compute(
            listOf(bank, debitCard),
            listOf(
                txn("A", 1, "CREDIT", 0.0, bal = 1000.0),
                txn("A-CARD", 2, "DEBIT", 250.0)   // swiped on the debit card
            ),
            emptyList()
        )
        assertEquals(1, p.banks.size)
        assertEquals("A", p.banks.single().account.id)
        assertEquals(750.0, p.totalInBanks, 0.001)
    }

    @Test
    fun hiddenAccountsAreLeftOutEntirely() {
        val a = acc("A"); val b = acc("B", hidden = true)
        val p = Portfolio.compute(
            listOf(a, b),
            listOf(txn("A", 1, "CREDIT", 0.0, bal = 100.0), txn("B", 1, "CREDIT", 0.0, bal = 900.0)),
            emptyList()
        )
        assertEquals(1, p.banks.size)
        assertEquals(100.0, p.totalInBanks, 0.001)
    }

    @Test
    fun messagesAwaitingReviewDoNotMoveAnyBalance() {
        val a = acc("A")
        val pending = txn("A", 2, "DEBIT", 500.0).copy(needsReview = true)
        val p = Portfolio.compute(
            listOf(a),
            listOf(txn("A", 1, "CREDIT", 0.0, bal = 1000.0), pending),
            emptyList()
        )
        assertEquals(1000.0, p.totalInBanks, 0.001)
    }

    @Test
    fun cardsAndWalletsAreSeparatedFromBanks() {
        val bank = acc("A")
        val card = acc("C", type = TYPE_CARD, limit = 10_000.0)
        val wallet = acc("W", type = TYPE_FASTAG)
        val p = Portfolio.compute(listOf(bank, card, wallet), emptyList(), emptyList())
        assertEquals(1, p.banks.size)
        assertEquals(1, p.cards.size)
        assertEquals(1, p.wallets.size)
    }

    @Test
    fun aTypedInBalanceAnchorsTheAccount() {
        val a = acc("A")
        val p = Portfolio.compute(
            listOf(a),
            listOf(txn("A", 20, "DEBIT", 100.0)),
            listOf(ManualAnchor(1, "A", 10, 800.0))
        )
        assertEquals(700.0, p.totalInBanks, 0.001)
        assertFalse(p.anyBankUnknown)
    }
}
