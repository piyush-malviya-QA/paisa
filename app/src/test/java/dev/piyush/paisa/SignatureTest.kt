package dev.piyush.paisa

import dev.piyush.paisa.data.Signature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A signature decides which messages a "not a transaction" rule silences. Getting
 * it too narrow only costs the user another tap; getting it too wide silences
 * real money, so the tests that matter most here are the ones asserting two
 * messages stay apart.
 */
class SignatureTest {

    @Test fun sameNoticeAtADifferentAmountAndDateIsTheSameShape() {
        val september = Signature.of(
            "Dear Customer, your A/c XX4471 will be debited Rs.499.00 on 15-09-26 towards SIP"
        )
        val october = Signature.of(
            "Dear Customer, your A/c XX4471 will be debited Rs.1,549.50 on 15-10-26 towards SIP"
        )
        assertEquals(september, october)
    }

    @Test fun theAccountMaskIsMaskedToo() {
        // The digits sit right after letters. An earlier version skipped a digit
        // following a letter, so XX4471 kept its "4" and the same notice about a
        // second account counted as a different kind of message.
        val one = Signature.of("Your A/c XX4471 will be debited Rs.499.00 towards SIP")
        val two = Signature.of("Your A/c XX8890 will be debited Rs.499.00 towards SIP")
        assertEquals(one, two)
        assertTrue(one, one.contains("A/c XX#"))
    }

    @Test fun aRealSpendAlertIsNotTheSameShapeAsAnInformationalNotice() {
        // Both come from HDFCBK and both parse as a debit. Ignoring the notice
        // must not take the spend alert with it.
        val notice = Signature.of(
            "Dear Customer, your A/c XX4471 will be debited Rs.499.00 on 15-09-26 towards SIP"
        )
        val spend = Signature.of(
            "Rs.320.00 spent on HDFC Bank Card XX4471 at SWIGGY on 15-09-26. Avl bal Rs.12,400.00"
        )
        assertNotEquals(notice, spend)
    }

    @Test fun whitespaceAndLineBreaksDoNotChangeTheShape() {
        val wrapped = Signature.of("Rs.320.00 spent\n  on Card XX4471\tat SWIGGY")
        val flat = Signature.of("Rs.320.00 spent on Card XX4471 at SWIGGY")
        assertEquals(flat, wrapped)
    }

    @Test fun onlyTheOpeningOfALongMessageDecidesItsShape() {
        // The known limit of truncation, written down rather than discovered: two
        // messages that agree for the first 120 characters are one kind of
        // message, however far they diverge after that.
        val head = "Dear Customer, this is a long standing instruction notice from your bank " +
                "about a payment arranged on your account number "
        assertTrue(head.length >= 120)
        assertEquals(
            Signature.of(head + "and it ends one way"),
            Signature.of(head + "and it ends another way entirely")
        )
    }

    @Test fun aShortMessageIsKeptWhole() {
        assertEquals("Bal in A/c XX# is Rs.#", Signature.of("Bal in A/c XX1234 is Rs.5,000.00"))
    }
}
