package dev.piyush.paisa

import dev.piyush.paisa.data.*
import dev.piyush.paisa.ui.*
import org.junit.Assert.*
import org.junit.Test

/**
 * Editing an account in Setup.
 *
 * The screen no longer writes as you type. It holds the edit in an AccountDraft
 * and turns it back into the two database fields on Save, so this is where a
 * wrong shape would move somebody's money to the wrong account.
 */
class SetupEditTest {

    private fun acc(
        id: String = "HDFC:1111",
        type: String = TYPE_BANK,
        linkedTo: String? = null,
        limit: Double? = null,
        hidden: Boolean = false,
        name: String = "Salary"
    ) = Account(
        id, id.substringBefore(':'), id.substringAfter(':'), type, name,
        creditLimit = limit, linkedTo = linkedTo, hidden = hidden
    )

    // -------------------------------------------------------------- round trip

    @Test
    fun aDraftOpensOnExactlyWhatIsStored() {
        val a = acc(type = TYPE_CARD, limit = 250000.0, hidden = true, name = "Regalia")
        val d = AccountDraft.of(a)
        assertEquals("Regalia", d.name)
        assertEquals(Shape.CREDIT, d.shape)
        assertEquals("250000", d.limit)
        assertTrue(d.hidden)
    }

    @Test
    fun savingAnUntouchedDraftChangesNothing() {
        val a = acc(type = TYPE_BANK, linkedTo = "ICICI:9999")
        val d = AccountDraft.of(a)
        assertEquals(a.type, d.type)
        assertEquals(a.linkedTo, d.linkedTo)
        assertEquals(a.creditLimit, d.creditLimit)
        assertEquals(a.hidden, d.hidden)
    }

    // ------------------------------------------------------------ shape to fields

    @Test
    fun eachShapeMapsToItsTwoDatabaseFields() {
        val base = AccountDraft("X", Shape.BANK, "", null, false)
        assertEquals(TYPE_BANK, base.type)
        assertNull(base.linkedTo)

        val credit = base.copy(shape = Shape.CREDIT)
        assertEquals(TYPE_CARD, credit.type)
        assertNull(credit.linkedTo)

        val debit = base.copy(shape = Shape.DEBIT, parent = "HDFC:2222")
        assertEquals(TYPE_BANK, debit.type)
        assertEquals("HDFC:2222", debit.linkedTo)

        val wallet = base.copy(shape = Shape.WALLET)
        assertEquals(TYPE_FASTAG, wallet.type)
        assertNull(wallet.linkedTo)
    }

    @Test
    fun leavingDebitCardDropsTheParent() {
        // A parent on anything but a debit card would hide the account from the
        // portfolio while its money kept landing somewhere else.
        val d = AccountDraft("X", Shape.DEBIT, "", "HDFC:2222", false)
        assertNull(d.copy(shape = Shape.BANK).linkedTo)
        assertNull(d.copy(shape = Shape.CREDIT).linkedTo)
        assertNull(d.copy(shape = Shape.WALLET).linkedTo)
    }

    @Test
    fun leavingCreditCardDropsTheLimit() {
        val d = AccountDraft("X", Shape.CREDIT, "50000", null, false)
        assertEquals(50000.0, d.creditLimit)
        assertNull(d.copy(shape = Shape.BANK).creditLimit)
    }

    @Test
    fun aLimitTypedWithCommasStillReads() {
        assertEquals(250000.0, AccountDraft("X", Shape.CREDIT, "2,50,000", null, false).creditLimit)
        assertEquals(1500.5, AccountDraft("X", Shape.CREDIT, " 1500.50 ", null, false).creditLimit)
    }

    @Test
    fun anEmptyLimitIsNoLimitRatherThanZero() {
        assertNull(AccountDraft("X", Shape.CREDIT, "", null, false).creditLimit)
    }

    @Test
    fun aWholeRupeeLimitLosesItsTrailingZero() {
        assertEquals("50000", limitText(50000.0))
        assertEquals("1500.5", limitText(1500.5))
        assertEquals("", limitText(null))
    }

    // ------------------------------------------------------------ what blocks save

    @Test
    fun aReadyDraftHasNothingBlockingIt() {
        assertNull(AccountDraft("Salary", Shape.BANK, "", null, false).problem(true))
        assertNull(AccountDraft("Regalia", Shape.CREDIT, "50000", null, false).problem(true))
        assertNull(AccountDraft("Card", Shape.DEBIT, "", "HDFC:2222", false).problem(true))
    }

    @Test
    fun aBlankNameBlocksSave() {
        assertNotNull(AccountDraft("   ", Shape.BANK, "", null, false).problem(true))
    }

    @Test
    fun aDebitCardWithoutAParentBlocksSave() {
        // The old screen let the chip commit nothing and looked saved anyway.
        assertNotNull(AccountDraft("Card", Shape.DEBIT, "", null, false).problem(true))
    }

    @Test
    fun aDebitCardWithNoOtherAccountSaysSoInstead() {
        val d = AccountDraft("Card", Shape.DEBIT, "", null, false)
        assertTrue(d.problem(hasParents = false)!!.contains("Add the bank account first"))
    }

    @Test
    fun aLimitThatIsNotANumberBlocksSave() {
        assertNotNull(AccountDraft("Regalia", Shape.CREDIT, "fifty thousand", null, false).problem(true))
    }

    // ------------------------------------------------------------ balance codes

    @Test
    fun aCodeDraftOpensOnWhatIsStoredAndSavesClean() {
        val c = BankCommand("HDFC", "5676712", "BAL", "18002703333")
        val d = CommandDraft.of(c)
        assertEquals("BAL", d.body)
        assertEquals("5676712", d.to)
        assertEquals("18002703333", d.call)
        assertNull(d.problem)
    }

    @Test
    fun anEmptyCodeFieldBlocksSave() {
        assertNotNull(CommandDraft("", "5676712", "1800").problem)
        assertNotNull(CommandDraft("BAL", " ", "1800").problem)
        assertNotNull(CommandDraft("BAL", "5676712", "").problem)
    }
}
