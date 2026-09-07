package dev.piyush.paisa

import dev.piyush.paisa.data.Account
import dev.piyush.paisa.data.BalanceAsk
import dev.piyush.paisa.data.BankCommand
import dev.piyush.paisa.data.TYPE_BANK
import dev.piyush.paisa.parse.Parser
import org.junit.Assert.*
import org.junit.Test

/** The reply a bank sends after a balance enquiry must turn into an anchor. */
class BalanceReplyTest {

    @Test
    fun readsCommonBalanceReplies() {
        val cases = listOf(
            "Your HDFC Bank A/c XX1111 balance is INR 18,087.61 as on 07-SEP-26" to 18087.61,
            "Avl Bal in your A/c XX2222 is Rs 4,120.50 -Kotak" to 4120.50,
            "A/c XX3333 Available Balance Rs.19.17 -UCO Bank" to 19.17,
            "Dear Customer, Balance: INR 1,05,900.00 in account ending 4444 -SBI" to 105900.00,
            "Clear Balance INR 500 in your account" to 500.0
        )
        for ((body, want) in cases) {
            val got = Parser.balanceFromReply(body)
            assertNotNull("no balance read from: $body", got)
            assertEquals(body, want, got!!, 0.001)
        }
    }

    @Test
    fun neverTreatsAnOtpAsABalance() {
        assertNull(Parser.balanceFromReply("123456 is the OTP. Do not share. Balance 999"))
    }

    @Test
    fun ignoresAMessageWithNoBalanceAtAll() {
        assertNull(Parser.balanceFromReply("Thank you for banking with us."))
    }

    @Test
    fun commandFillsInTheAccountDigits() {
        val cmd = BankCommand("ICICI", "9215676766", "IBAL {last4}", "02230256767")
        val acc = Account("ICICI:1234", "ICICI", "1234", TYPE_BANK, "ICICI 1234")
        assertEquals("IBAL 1234", BalanceAsk.buildBody(cmd, acc))
    }

    @Test
    fun commandWithoutAPlaceholderIsSentAsIs() {
        val cmd = BankCommand("HDFC", "5676712", "BAL", "18002703333")
        val acc = Account("HDFC:1111", "HDFC", "1111", TYPE_BANK, "HDFC 1111")
        assertEquals("BAL", BalanceAsk.buildBody(cmd, acc))
    }
}

/** Regressions from the first real use of the balance enquiry on a phone. */
class BalanceReplyFieldTest {

    @Test
    fun kotakReplyWithALongGapIsRead() {
        // This is the shape that failed on the phone. The number sits far past the
        // word "Balance", so the old 40 character gap missed it entirely.
        val p = Parser.balanceFromReply(
            "Available Balance in your Kotak Bank Account XXXXXX2222 is Rs.4,120.50 as on 07-Sep-2026"
        )
        assertNotNull(p)
        assertEquals(4120.50, p!!, 0.001)
    }

    @Test
    fun theAccountNumberIsNeverMistakenForTheBalance() {
        val p = Parser.balanceFromReply(
            "Balance in A/c XXXXXX2222 : Rs 4,120.50 -Kotak Bank"
        )
        assertEquals(4120.50, p!!, 0.001)
    }

    @Test
    fun bareNumberWithDecimalsStillWorks() {
        assertEquals(2010.22, Parser.balanceFromReply("Avl bal 2010.22")!!, 0.001)
    }

    @Test
    fun hdfcServiceErrorIsNotReadAsABalance() {
        // What HDFC replied when the old shortcode was used.
        assertNull(Parser.balanceFromReply(
            "This transaction is currently unavailable, Just type your query and send " +
            "to 7308080808 to experience our New and Enhanced HDFC Bank SMSBanking services ."
        ))
    }

    @Test
    fun aStrongKeywordWinsOverAWeakOne() {
        // "minimum balance of Rs.1000" must not beat the real available balance.
        val p = Parser.balanceFromReply(
            "Avl Bal Rs 250.00. Minimum balance of Rs.1000 is required in your account."
        )
        assertEquals(250.0, p!!, 0.001)
    }
}
