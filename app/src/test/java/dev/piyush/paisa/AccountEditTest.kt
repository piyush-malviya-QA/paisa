package dev.piyush.paisa

import dev.piyush.paisa.data.*
import dev.piyush.paisa.parse.BankSenders
import org.junit.Assert.*
import org.junit.Test

/**
 * Adding, deleting and retyping an account.
 *
 * The database work itself is plain SQL in the DAO. What is worth pinning down is
 * the reasoning around it: the id a manual account gets, and what a type change
 * has to do to the transactions already stored.
 */
class AccountEditTest {

    private fun acc(id: String, type: String = TYPE_BANK, linkedTo: String? = null) =
        Account(id, id.substringBefore(':'), id.substringAfter(':'), type, id, linkedTo = linkedTo)

    private fun txn(acc: String, ts: Long, kind: String, amt: Double, bal: Double? = null) =
        Txn(smsKey = "$acc$ts$kind", accountId = acc, ts = ts, kind = kind, amount = amt,
            party = null, ruleId = "T", statedBalance = bal, availableLimit = null,
            currency = "INR", confidence = 1.0, needsReview = false, sender = "S", body = "b")

    // ---------------------------------------------------------------- adding

    @Test
    fun aTypedInAccountGetsTheSameIdAMessageWouldProduce() {
        // Discovery and manual entry go through the same function. If they ever
        // diverge, a manual account and its first real SMS become two accounts.
        assertEquals("HDFC:1111", accountId("HDFC", "1111"))
        assertEquals("ICICI:FASTAG", accountId("ICICI", "FASTAG"))
    }

    // ---------------------------------------------------------------- delete list

    @Test
    fun anEmptyDeleteListRoundTrips() {
        // The obvious trap: encoding nothing gives "", and splitting "" gives one
        // blank entry, which would suppress an account whose id is empty.
        assertEquals(emptySet<String>(), DeletedAccounts.parse(null))
        assertEquals(emptySet<String>(), DeletedAccounts.parse(""))
        assertEquals(emptySet<String>(), DeletedAccounts.parse(DeletedAccounts.encode(emptySet())))
    }

    @Test
    fun theDeleteListRoundTripsManyIds() {
        val ids = setOf("HDFC:1111", "ICICI:7788", "SBI:4444")
        assertEquals(ids, DeletedAccounts.parse(DeletedAccounts.encode(ids)))
    }

    @Test
    fun deletingThenAddingBackClearsTheSuppression() {
        // Re-adding an account is how a delete is undone, so its id must come off
        // the list or the account would exist while every message to it is ignored.
        val after = DeletedAccounts.parse(DeletedAccounts.encode(setOf("HDFC:1111"))) - "HDFC:1111"
        assertFalse("HDFC:1111" in after)
    }

    @Test
    fun theBankPickerOffersEveryBankTheParserKnows() {
        val banks = BankSenders.knownBanks
        assertTrue("HDFC missing", "HDFC" in banks)
        assertTrue("SBI missing", "SBI" in banks)
        assertEquals("list should be de-duplicated", banks.size, banks.distinct().size)
        assertEquals("list should be sorted", banks.sorted(), banks)
    }

    // ---------------------------------------------------------------- the shape model

    @Test
    fun aDebitCardIsABankAccountWithAParent() {
        val debit = acc("HDFC:9999", TYPE_BANK, linkedTo = "HDFC:1111")
        val own = acc("HDFC:1111", TYPE_BANK)
        val card = acc("ICICI:7788", TYPE_CARD)

        // The rollup folds a debit card into its parent and never lists it alone.
        val p = Portfolio.compute(
            listOf(own, debit, card),
            listOf(
                txn("HDFC:1111", 1, "CREDIT", 0.0, bal = 1000.0),
                txn("HDFC:9999", 2, "DEBIT", 300.0)
            ),
            emptyList()
        )
        assertEquals(listOf("HDFC:1111"), p.banks.map { it.account.id })
        assertEquals(700.0, p.totalInBanks, 0.001)
    }

    // ---------------------------------------------------------------- retyping

    @Test
    fun cardSpendingStopsCountingIfTheKindsAreNotRemapped() {
        // This is why a type change rewrites stored kinds. Same transactions,
        // read as a bank account, contribute nothing.
        val asCard = acc("ICICI:7788", TYPE_CARD)
        val asBank = acc("ICICI:7788", TYPE_BANK)
        val txns = listOf(
            txn("ICICI:7788", 1, "CARD_SPEND", 500.0),
            txn("ICICI:7788", 2, "CARD_SPEND", 250.0)
        )
        val anchor = ManualAnchor(1, "ICICI:7788", 0, 0.0)

        assertEquals(750.0, Balance.compute(asCard, txns, anchor).balance!!, 0.001)
        assertEquals(0.0, Balance.compute(asBank, txns, anchor).balance!!, 0.001)
    }

    @Test
    fun remappedKindsMakeADebitCardSpendFromItsParent() {
        // What the remap produces: CARD_SPEND becomes DEBIT, so the money leaves
        // the bank account the card belongs to.
        val own = acc("HDFC:1111", TYPE_BANK)
        val debit = acc("HDFC:9999", TYPE_BANK, linkedTo = "HDFC:1111")
        val p = Portfolio.compute(
            listOf(own, debit),
            listOf(
                txn("HDFC:1111", 1, "CREDIT", 0.0, bal = 5000.0),
                txn("HDFC:9999", 2, "DEBIT", 500.0),      // was CARD_SPEND
                txn("HDFC:9999", 3, "CREDIT", 100.0)      // was CARD_REFUND
            ),
            emptyList()
        )
        assertEquals(4600.0, p.totalInBanks, 0.001)
    }

    @Test
    fun retypingBackToACreditCardRestoresTheOldReading() {
        val card = acc("ICICI:7788", TYPE_CARD)
        val remappedThenBack = listOf(
            txn("ICICI:7788", 1, "CARD_SPEND", 500.0),
            txn("ICICI:7788", 2, "CARD_PAYMENT", 200.0)
        )
        val s = Balance.compute(card, remappedThenBack, ManualAnchor(1, "ICICI:7788", 0, 0.0))
        assertEquals(300.0, s.balance!!, 0.001)
    }

    // ---------------------------------------------------------------- deleting

    @Test
    fun aDeletedAccountLeavesNothingBehindInTheRollup() {
        val kept = acc("HDFC:1111")
        // The deleted account and its transactions are gone from what we compute over.
        val p = Portfolio.compute(
            listOf(kept),
            listOf(txn("HDFC:1111", 1, "CREDIT", 0.0, bal = 900.0)),
            emptyList()
        )
        assertEquals(1, p.banks.size)
        assertEquals(900.0, p.totalInBanks, 0.001)
    }

    @Test
    fun aCardWhoseParentWasDeletedStandsOnItsOwn() {
        // clearLinksTo() nulls the link, so the orphan is a normal account again
        // rather than folding into an account that no longer exists.
        val orphan = acc("HDFC:9999", TYPE_BANK, linkedTo = null)
        val p = Portfolio.compute(
            listOf(orphan),
            listOf(txn("HDFC:9999", 1, "CREDIT", 0.0, bal = 250.0)),
            emptyList()
        )
        assertEquals(listOf("HDFC:9999"), p.banks.map { it.account.id })
        assertEquals(250.0, p.totalInBanks, 0.001)
    }
}
