package dev.piyush.paisa

import dev.piyush.paisa.parse.BankParser
import dev.piyush.paisa.parse.CardParser
import org.junit.Assert.*
import org.junit.Test

/**
 * The account id must not contain the account type. In build 1 it did, so changing a
 * type in Setup made the app create a second, duplicate account for the same card.
 */
class AccountIdTest {

    private fun idOf(sender: String, body: String): String? {
        val p = CardParser.parse(sender, body) ?: BankParser.parse(sender, body) ?: return null
        val l4 = p.last4 ?: return null
        return "${p.bank}:$l4"
    }

    @Test
    fun idHasNoTypeInIt() {
        val id = idOf("AX-HDFCBK-S",
            "Spent Rs.471.12 On HDFC Bank Card 5555 At ZOMATO On 2026-02-08:13:21:52." +
            "Not You? To Block+Reissue Call 18002586161/SMS BLOCK CC 5555 to 7308080808")
        assertEquals("HDFC:5555", id)
        assertFalse("type must not be part of the id", id!!.contains("CARD"))
    }

    @Test
    fun sameCardAlwaysGivesTheSameId() {
        val a = idOf("AX-HDFCBK-S",
            "Spent Rs.100.00 On HDFC Bank Card 5555 At SHOP On 2026-02-08:10:00:00. SMS BLOCK CC 5555 to 7308080808")
        val b = idOf("AD-HDFCBK-S",
            "DEAR HDFCBANK CARDMEMBER, PAYMENT OF Rs. 500.00 RECEIVED TOWARDS YOUR CREDIT CARD ENDING WITH 5555 ON 3-2-2026.")
        assertEquals(a, b)
    }

    @Test
    fun messageWithNoAccountNumberMakesNoAccount() {
        val id = idOf("JD-ICICIT-S",
            "Congrats! Rs 612.26 cashback credited to ICICI Bank Credit Card on 28-Jan-26. For details check Card statement")
        assertNull("no account number means no account, it must go to review instead", id)
    }
}
