package dev.piyush.paisa

import dev.piyush.paisa.parse.BankParser
import dev.piyush.paisa.parse.CardParser
import dev.piyush.paisa.parse.Kind
import dev.piyush.paisa.parse.Parsed
import org.junit.Assert.*
import org.junit.Test

/**
 * Runs the parser over the real inbox export (2,596 messages) that this app was built from.
 * The Python reference run parsed 97.6% of bank messages. Kotlin must match that.
 */
class ParserTest {

    /** CardParser first, then BankParser - the ordering every caller must use. */
    private fun parse(sender: String?, body: String?): Parsed? =
        CardParser.parse(sender, body) ?: BankParser.parse(sender, body)

    private data class Row(val sender: String, val body: String)

    /**
     * The corpus is a real SMS inbox, so it is deliberately not in git.
     * Without it this one test skips. Every other test still runs.
     */
    private fun corpus(): List<Row> {
        val stream = javaClass.classLoader!!.getResourceAsStream("corpus.tsv")
        org.junit.Assume.assumeTrue(
            "corpus.tsv not present, skipping the full corpus check", stream != null
        )
        return stream!!
            .bufferedReader().readLines().mapNotNull { line ->
                val i = line.indexOf('\t')
                if (i < 0) null
                else Row(line.substring(0, i), line.substring(i + 1)
                    .replace("\\n", "\n").replace("\\\\", "\\"))
            }
    }

    @Test
    fun corpusParseRateIsHigh() {
        val rows = corpus()
        assertTrue("corpus did not load", rows.size > 2500)

        var kept = 0
        var parsed = 0
        var review = 0
        val kinds = HashMap<String, Int>()

        for (r in rows) {
            val p = parse(r.sender, r.body) ?: continue
            kept++
            if (p.kind == Kind.UNKNOWN) review++ else {
                parsed++
                kinds[p.kind.name] = (kinds[p.kind.name] ?: 0) + 1
            }
        }
        val rate = parsed.toDouble() / kept
        println("kept=$kept parsed=$parsed review=$review rate=${"%.3f".format(rate)}")
        println("kinds=$kinds")

        assertTrue("kept too few bank messages: $kept", kept > 1700)
        assertTrue("parse rate too low: $rate", rate > 0.98)
        assertTrue("debits missing", (kinds["DEBIT"] ?: 0) > 1400)
        assertTrue("credits missing", (kinds["CREDIT"] ?: 0) > 70)
        assertTrue("card spends missing", (kinds["CARD_SPEND"] ?: 0) > 50)
        assertTrue("card payments missing", (kinds["CARD_PAYMENT"] ?: 0) > 40)
    }

    // ---- regressions for the bugs found in build 1 ----

    @Test
    fun sixDigitMaskTakesTheLastFourDigits() {
        // "XX161111" used to become account 1695. It is really 1111.
        val p = parse("JM-HDFCBK-S",
            "UPDATE: INR 590 debited from HDFC Bank A/c XX161111 on 09-DEC-25. " +
            "For: DEBIT CARD ANNUAL FEE. Avl bal:INR 20,771.61")!!
        assertEquals("1111", p.last4)
        assertEquals(590.0, p.amount!!, 0.001)
    }

    @Test
    fun longSbiMaskTakesTheLastFourDigits() {
        val p = parse("AX-CBSSBI-S",
            "Your AC XXXXX424444 Debited INR 2,64,926.00 on 25/08/25 -Service Charge. Avl Bal INR 9,568.47.-SBI")!!
        assertEquals("4444", p.last4)
    }

    @Test
    fun namedGroupsFixTheMissingAccount() {
        // This used to return a null account because the group numbers shifted.
        val p = parse("VM-HDFCBK-S",
            "Alert! Paid Rs. 2807.00 For: Credit Card payment From HDFC Bank A/c XX1111 Via Online Banking.")!!
        assertEquals("1111", p.last4)
        assertEquals(Kind.DEBIT, p.kind)
        assertEquals(2807.0, p.amount!!, 0.001)
    }

    @Test
    fun kotakDebitCardIsRead() {
        val p = parse("VM-KOTAKB-S",
            "You've spent Rs.2.00 thru Kotak Bank Debit Card XX8888 at AMAZONAWSESC on 27/06/2025 Avl bal 2010.22")!!
        assertEquals(Kind.DEBIT, p.kind)
        assertEquals("8888", p.last4)
        assertTrue("must be marked as a card, so it folds into the bank account", p.viaCard)
        assertEquals(2010.22, p.statedBalance!!, 0.001)
    }

    @Test
    fun kotakUpiOutCapturesMultiWordPartyWithSlashAc() {
        val p = parse("VM-KOTAKB-S",
            "Sent Rs.39766.00 from Kotak Bank A/c X0068 to HDFC ERGO GIC OTHER  on 10-09-26. UPI Ref 618747273122. Not done by you? Tap https://kotak.bank.in/KBANKT/Fraud")!!
        assertEquals("KOTAK_UPI_OUT", p.ruleId)
        assertEquals(Kind.DEBIT, p.kind)
        assertEquals("0068", p.last4)
        assertEquals(39766.00, p.amount!!, 0.001)
        assertEquals("HDFC ERGO GIC OTHER", p.party)
    }

    @Test
    fun kotakUpiOutCapturesShortPartyName() {
        val p = parse("VM-KOTAKB-S",
            "Sent Rs.25.00 from Kotak Bank A/c X0068 to Aaryan Traders on 05-09-26. UPI Ref 475108566060. Not done by you? Tap https://kotak.bank.in/KBANKT/Fraud")!!
        assertEquals("KOTAK_UPI_OUT", p.ruleId)
        assertEquals(Kind.DEBIT, p.kind)
        assertEquals("0068", p.last4)
        assertEquals(25.00, p.amount!!, 0.001)
        assertEquals("Aaryan Traders", p.party)
    }

    @Test
    fun verificationCodeIsNotReadAsATransaction() {
        // Not every bank/gateway says "OTP" - some call it a verification code.
        // The noise filter needs to catch that shape too, or the amount it
        // quotes for the pending transaction gets read as a completed one.
        val p = parse("JD-ICICIB-S",
            "445566 is your verification code for INR 4094.00 spent on ICICI Bank Card XX7008 at AMAZON. Valid for 10 minutes.")
        assertNull(p)
    }

    @Test
    fun pluralOtpsIsStillNoise() {
        // \bOTP\b alone doesn't match "OTPs" - there's no word boundary between
        // "P" and "s", so a real message like this slipped past it before.
        val p = parse("AD-ICICIT-S",
            "761375 is One-Time Password for INR 4094.00 transaction towards AMAZON using " +
                    "ICICI Bank Credit Card XX7008. OTPs are SECRET. DO NOT disclose")
        assertNull(p)
    }

    @Test
    fun hdfcCreditCardSpendIsRead() {
        val p = parse("JD-HDFCBK-S",
            "Spent Rs.513.98 On HDFC Bank Card 9166 At WWWBIGBASKETCOM On 2026-09-11:09:11:11.Not You? To Block+Reissue Call 18002586161/SMS BLOCK CC 9166 to 7308080808")!!
        assertEquals("HDFC_CC_SPEND", p.ruleId)
        assertEquals(Kind.CARD_SPEND, p.kind)
        assertEquals("9166", p.last4)
        assertEquals(513.98, p.amount!!, 0.001)
        assertEquals("WWWBIGBASKETCOM", p.party)
    }

    @Test
    fun hdfcCreditCardTxnWordingWithUpiRefIsRead() {
        // A newer HDFC wording: "Txn Rs.X On HDFC Bank Card N At <party> by
        // UPI <ref> On <date>", instead of "Spent Rs.X On HDFC Bank Card N".
        val p = parse("VM-HDFCBK-S",
            "Txn Rs.871.00\nOn HDFC Bank Card 9166\nAt 1mgtechnologies@ptybl \nby UPI 233867284282\nOn 17-09\n" +
            "Not You?\nCall 18002586161/SMS BLOCK CC 9166 to 7308080808")!!
        assertEquals("HDFC_CC_TXN", p.ruleId)
        assertEquals(Kind.CARD_SPEND, p.kind)
        assertEquals("9166", p.last4)
        assertEquals(871.00, p.amount!!, 0.001)
        assertEquals("1mgtechnologies@ptybl", p.party)
    }

    @Test
    fun hdfcCreditCardTxnWordingWithoutUpiRefIsRead() {
        // Same wording, but a plain POS spend with no "by UPI <ref>" clause.
        val p = parse("VM-HDFCBK-S",
            "Txn Rs.500.00 On HDFC Bank Card 9166 At Some Merchant Store On 18-09 " +
            "Not You? Call 18002586161/SMS BLOCK CC 9166 to 7308080808")!!
        assertEquals("HDFC_CC_TXN", p.ruleId)
        assertEquals(Kind.CARD_SPEND, p.kind)
        assertEquals("9166", p.last4)
        assertEquals(500.00, p.amount!!, 0.001)
        assertEquals("Some Merchant Store", p.party)
    }

    @Test
    fun genericFallbackCatchesAnUnseenFormat() {
        // Wording no rule has ever seen. The app must still get it right.
        val p = parse("VM-KOTAKB-S",
            "Your Kotak Bank A/c XX2222 stands debited by INR 250.00 for a UPI payment. Avl Bal Rs 4,120.50")!!
        assertTrue("should come from the generic extractor", p.generic)
        assertEquals(Kind.DEBIT, p.kind)
        assertEquals("2222", p.last4)
        assertEquals(250.0, p.amount!!, 0.001)
        assertEquals(4120.50, p.statedBalance!!, 0.001)
    }

    @Test
    fun reversalsReduceWhatYouOwe() {
        val p = parse("AD-HDFCBK-S",
            "Transaction Reversed!On HDFC Bank CREDIT Card xx6666 Amt: Rs.857.93 By Test Merchant Ltd On 2025-07-11:23:15:52")!!
        assertEquals(Kind.CARD_REFUND, p.kind)
        assertEquals("6666", p.last4)
    }

    @Test
    fun hdfcUpiDebit() {
        val p = parse("JD-HDFCBK-S",
            "Sent Rs.40.00\nFrom HDFC Bank A/C *1111\nTo Test Traders\nOn 12/02/26\nRef 000000000000")!!
        assertEquals(Kind.DEBIT, p.kind)
        assertEquals("1111", p.last4)
        assertEquals(40.0, p.amount!!, 0.001)
        assertEquals("Test Traders", p.party)
    }

    @Test
    fun ucoDebitCarriesBalance() {
        val p = parse("AD-UCOBNK-S",
            "A/c XX3333 Debited with Rs.5.00 on 29-12-2025 by UCO-UPI.Avl Bal Rs.19.17.")!!
        assertEquals(Kind.DEBIT, p.kind)
        assertEquals(5.0, p.amount!!, 0.001)
        assertEquals(19.17, p.statedBalance!!, 0.001)
    }

    @Test
    fun debitCardIsNotACreditCard() {
        val dc = parse("JD-HDFCBK",
            "Rs.8000 withdrawn from HDFC Bank Card x9999 at Ramakona on 2025-04-12:12:40:48 " +
            "Avl bal: 33307.39.Not You? Call 18002586161/SMS BLOCK DC 9999 to 7308080808")!!
        assertEquals(Kind.DEBIT, dc.kind)
        assertEquals(33307.39, dc.statedBalance!!, 0.001)

        val cc = parse("AX-HDFCBK-S",
            "Spent Rs.471.12 On HDFC Bank Card 5555 At ZOMATO new On 2026-02-08:13:21:52." +
            "Not You? To Block+Reissue Call 18002586161/SMS BLOCK CC 5555 to 7308080808")!!
        assertEquals(Kind.CARD_SPEND, cc.kind)
        assertEquals("5555", cc.last4)
    }

    @Test
    fun foreignCurrencySpendGoesToReview() {
        val p = parse("JX-ICICIT-S",
            "USD 10.00 spent using ICICI Bank Card XX7777 on 12-Jan-26 on Trae. " +
            "Avl Limit: INR 70,844.50.")!!
        assertEquals(Kind.CARD_SPEND, p.kind)
        assertEquals("USD", p.currency)
        assertTrue("FX spend must be low confidence", p.confidence < 0.7)
        assertEquals(70844.50, p.availableLimit!!, 0.001)
    }

    @Test
    fun otpAndPromosAreDropped() {
        assertNull(parse("VM-HDFCBK-S", "123456 is the OTP for your transaction. Do not share."))
        assertNull(parse("JD-HDFCBN-S", "Your A/c is pre-approved for a Personal Loan. Check details."))
        assertNull(parse("JM-PHONPE-S", "Sent Rs.30.00 from your account"))  // not a bank sender
    }
}
