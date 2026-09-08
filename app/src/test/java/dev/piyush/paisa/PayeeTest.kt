package dev.piyush.paisa

import dev.piyush.paisa.data.*
import org.junit.Assert.*
import org.junit.Test

/**
 * A bank writes the same shop three ways. These lock down the rules that turn
 * all three into one payee, and the ones that read a payee out of a message the
 * parser never captured one from.
 */
class PayeeTest {

    private fun txn(party: String?, body: String = "no payee here") =
        Txn(
            id = 1, smsKey = "k", accountId = "A", ts = 1, kind = "DEBIT", amount = 10.0,
            party = party, ruleId = "R", statedBalance = null, availableLimit = null,
            currency = "INR", confidence = 1.0, needsReview = false, sender = "S", body = body
        )

    @Test
    fun sameShopWrittenThreeWaysBecomesOnePayee() {
        val a = Payees.canonical("SWIGGY")!!
        val b = Payees.canonical("Swiggy Ltd")!!
        val c = Payees.canonical("PAYTM*SWIGGY 8842119")!!
        assertEquals(a.key, b.key)
        assertEquals(a.key, c.key)
        assertEquals("Swiggy", a.name)
    }

    @Test
    fun companySuffixesAreDroppedOnlyWhileAWordRemains() {
        assertEquals("reliance", Payees.canonical("RELIANCE PVT LTD")!!.key)
        assertEquals("ltd", Payees.canonical("LTD")!!.key)
    }

    @Test
    fun referenceNumbersDoNotSplitOnePayeeIntoMany() {
        val one = Payees.canonical("BIGBASKET 998877665")!!
        val two = Payees.canonical("BIGBASKET 112233445")!!
        assertEquals(one.key, two.key)
    }

    @Test
    fun railPrefixIsRemoved() {
        assertEquals("dmart", Payees.canonical("POS DMART")!!.key)
        assertEquals("acmefoods", Payees.canonical("NEFT/ACME FOODS")!!.key)
    }

    @Test
    fun upiHandleIsAPerson() {
        val p = Payees.canonical("ramesh.kumar@okhdfc")!!
        assertEquals(PayeeKind.PERSON, p.kind)
        assertEquals("rameshkumar", p.key)
    }

    @Test
    fun aQrHandleIsAShopNotAPerson() {
        assertEquals(PayeeKind.MERCHANT, Payees.canonical("paytmqr281005@paytm")!!.kind)
        assertEquals(PayeeKind.MERCHANT, Payees.canonical("q83746251@ybl")!!.kind)
    }

    @Test
    fun aPhoneNumberKeepsItsLastTenDigits() {
        val bare = Payees.canonical("9876543210")!!
        val vpa = Payees.canonical("919876543210@ybl")!!
        assertEquals("9876543210", bare.key)
        assertEquals(bare.key, vpa.key)
        assertEquals(PayeeKind.PERSON, vpa.kind)
    }

    @Test
    fun shortNamesKeepShouting() {
        assertEquals("KFC", Payees.canonical("KFC")!!.name)
    }

    @Test
    fun bankWordingIsNotAPayee() {
        assertNull(Payees.canonical("A/C"))
        assertNull(Payees.canonical("balance"))
        assertNull(Payees.canonical("   "))
        assertNull(Payees.canonical(null))
        assertNull(Payees.canonical("998877"))
    }

    @Test
    fun payeeIsReadOutOfAnUcoMessageThatHasNoParty() {
        val body = "Your UCO Bank A/c XX4455 is debited with Rs.450.00 " +
                "trf to AMAZON PAY INDIA Refno 123456789"
        val p = Payees.of(txn(null, body))
        assertNotNull(p)
        assertEquals("amazonpayindia", p!!.key)
    }

    @Test
    fun payeeIsReadOutOfAVpaMessageThatHasNoParty() {
        val body = "Rs.200 credited to A/c XX1122 from VPA sunita@okaxis on 04-09-25"
        val p = Payees.of(txn(null, body))
        assertEquals("sunita", p?.key)
        assertEquals(PayeeKind.PERSON, p?.kind)
    }

    @Test
    fun payeeIsReadOutOfAMandateMessage() {
        val body = "INR 2499.00 deducted from A/C No. XX9911 towards NETFLIX SUBSCRIPTION UMRN 88"
        assertEquals("netflixsubscription", Payees.of(txn(null, body))?.key)
    }

    @Test
    fun aTimeIsNeverMistakenForAPayee() {
        val body = "Rs.100 debited at 10:30 on 04-09-25. Avl bal Rs.500"
        assertNull(Payees.of(txn(null, body)))
    }

    @Test
    fun aCapturedPartyWinsOverTheMessageBody() {
        val p = Payees.of(txn("SWIGGY", "Sent Rs.100 to someone@upi"))
        assertEquals("swiggy", p?.key)
    }

    @Test
    fun theCacheAnswersTheSameThingTwice() {
        val cache = PayeeCache()
        val t = txn("SWIGGY LTD")
        assertEquals(cache.of(t), cache.of(t))
        assertEquals("swiggy", cache.of(t)?.key)
    }
}
