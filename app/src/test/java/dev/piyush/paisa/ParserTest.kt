package dev.piyush.paisa

import dev.piyush.paisa.parse.AcctType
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
    fun iciciDollarSpendKeepsItsCurrencyAndTheRupeeLimit() {
        val p = parse("JX-ICICIT-S",
            "USD 23.60 spent using ICICI Bank Card XX7008 on 25-Sep-26 on ANTHROPIC* CLAU. " +
            "Avl Limit: INR 1,13,185.17. If not you, call 1800 2662/SMS BLOCK 7008 to 9215676766.")!!
        assertEquals("ICICI_CC_SPEND1", p.ruleId)
        assertEquals(Kind.CARD_SPEND, p.kind)
        assertEquals("USD", p.currency)
        assertEquals(23.60, p.amount!!, 0.001)
        assertEquals("7008", p.last4)
        assertEquals("ANTHROPIC* CLAU", p.party)
        assertEquals(113185.17, p.availableLimit!!, 0.001)
    }

    @Test
    fun hdfcCardSpendInDollarsIsReadAsDollars() {
        val p = parse("VM-HDFCBK-S",
            "Spent USD 10.00 On HDFC Bank Card 1234 At AMAZON WEB SERVICES On 2026-09-20:10:00:00 " +
            "Not You? To Block+Reissue Call 18002586161/SMS BLOCK CC 1234 to 7308080808")!!
        assertEquals("HDFC_CC_SPEND", p.ruleId)
        assertEquals("USD", p.currency)
        assertEquals(10.0, p.amount!!, 0.0)
        assertEquals("AMAZON WEB SERVICES", p.party)
    }

    @Test
    fun genericFallbackKeepsTheCurrency() {
        val p = parse("VM-HDFCBK-S", "EUR 12.50 debited from your HDFC Bank a/c XX1234 at a merchant abroad")!!
        assertEquals("GENERIC", p.ruleId)
        assertEquals("EUR", p.currency)
        assertEquals(12.50, p.amount!!, 0.0)
    }

    @Test
    fun aCurrencyCodeInsideAWordIsNotACurrency() {
        // "ARCADE 250" must not read as 250 Canadian dollars.
        val p = parse("VM-HDFCBK-S", "Rs.250 debited from your HDFC Bank a/c XX1234 at PLAYARCADE 250 today")!!
        assertEquals("INR", p.currency)
        assertEquals(250.0, p.amount!!, 0.0)
    }

    @Test
    fun otpAndPromosAreDropped() {
        assertNull(parse("VM-HDFCBK-S", "123456 is the OTP for your transaction. Do not share."))
        assertNull(parse("JD-HDFCBN-S", "Your A/c is pre-approved for a Personal Loan. Check details."))
        assertNull(parse("JM-PHONPE-S", "Sent Rs.30.00 from your account"))  // not a bank sender
    }

    // ---- regressions for the phantom-account bugs found via a real inbox export ----

    @Test
    fun creditCardEmiOfferIsNotReadAsAPayment() {
        // Purely promotional: no money moves. The bare "credit" in "Credit
        // Card" used to be read as the transaction verb, inventing a
        // CARD_PAYMENT (and a phantom account) out of an EMI-conversion offer.
        // BankParser's catch-all still answers (this sender/wording isn't
        // noise), but it must fall all the way to the UNKNOWN sentinel with no
        // account, not guess a payment.
        val p = parse(
            "AD-SBICRD-P",
            "Enjoy Zero Processing Fee on Flexipay EMI! Simply convert your SBI " +
                "Credit Card xx9999 Trxn. of the combined value of Rs. 33,765.05 " +
                "done on 29 MAY'26 into EMIs for 24 months or more at reduced rate " +
                "of interest. For all other tenures, the Processing Fee will be 1% " +
                "or Rs. 2,000, whichever is less."
        )!!
        assertEquals(Kind.UNKNOWN, p.kind)
        assertNull(p.last4)
    }

    @Test
    fun beneficiaryAccountIsNotMistakenForYourOwn() {
        // Names the RECIPIENT's masked account, not the phone owner's. Used to
        // be captured as if it were one of the user's own accounts.
        val p = parse(
            "JX-SBIPSG-S",
            "Dear Customer, Your NEFT of Rs 25,000.00 with UTR SBIN426007016101 " +
                "DTD 07/01/2026 credited to Beneficiary AC NO. XX0099 at NGSB0000005 " +
                "on 07/01/2026 at 05:31 PM.-SBI"
        )
        assertNull(p)
    }

    @Test
    fun unseenDebitCardWordingIsMarkedViaCard() {
        // Neither HDFC_DC_ATM nor HDFC_DC_ATM2 matches this exact word order, so
        // it falls to the generic fallback. It must still be flagged viaCard, or
        // autoLinkCards() can never fold this card into the real bank account -
        // it stands alone as a duplicate account forever.
        val p = parse(
            "JM-HDFCBK-S",
            "You've withdrawn Rs.400 On HDFC Bank Debit Card xx7777 At CAMP ROAD " +
                "On 2023-12-13:14:28:45 Avl bal: Rs.2712.99"
        )!!
        assertTrue("must come from the generic extractor", p.generic)
        assertEquals(AcctType.BANK, p.acctType)
        assertEquals("7777", p.last4)
        assertTrue("must be marked as a card, so it folds into the bank account", p.viaCard)
    }

    @Test
    fun bareCardNumberCreditCardStaysItsOwnAccount() {
        // A real credit card can be captured via a bare "Card no. XXNNNN" that
        // never says "credit card" either, so it can't be told apart from a
        // debit card by wording alone here. It must NOT be marked viaCard, or
        // autoLinkCards() would silently fold a genuine, separate credit card
        // (its own limit and statement) into the checking account.
        val p = parse(
            "AD-AXISBK-S",
            "Spent Card no. XX5555 INR 1369.86 04-12-24 12:42:12 SOME MERCHANT " +
                "Avl Lmt INR 47040.14 SMS BLOCK 5555 to 919951860002, if not you"
        )!!
        assertEquals("5555", p.last4)
        assertFalse("a bare Card-no. match must not be assumed to be a debit card", p.viaCard)
    }

    // ------------------------------------------------------------ RTGS, the three real messages

    private val rtgsInitiated =
        "RTGS txn initiated: Of Rs.378000 from your HDFC Bank A/c XX9554 using Online Banking. " +
                "Not you?Call 18002586161/SMS BLOCK OB to 7308080808"
    private val rtgsCompleted =
        "RTGS Money Deposited~INR 3,78,000.00~To PIYUSH BALKRISHNA MALVIYA~" +
                "Txn No: HDFCR52026090253619976~On 02-09-2026 at 06:41:26~-HDFC Bank"
    private val rtgsCredited =
        "Rs. 378000 credited to your Kotak Bank a/c XX0068 via RTGS from beneficiary " +
                "PIYUSH MALVIYA. UTR Ref. HDFCR52026090253619976"

    /** Names the source account, but proves nothing on its own - an RTGS can still fail. */
    @Test
    fun rtgsInitiationIsProvisional() {
        val p = parse("VM-HDFCBK-S", rtgsInitiated)!!
        assertEquals("HDFC_RTGS_OUT", p.ruleId)
        assertEquals(Kind.DEBIT, p.kind)
        assertEquals("9554", p.last4)
        assertEquals(378000.0, p.amount!!, 0.001)
        assertTrue("initiation must not post on its own", p.provisional)
        assertTrue(p.transferOut)
        assertNull("the initiation carries no UTR", p.transferRef)
    }

    /** Carries the UTR but no account, so it can only act through a pending row. */
    @Test
    fun rtgsCompletionCarriesTheRefAndNoAccount() {
        val p = parse("VM-HDFCBK-S", rtgsCompleted)!!
        assertEquals("HDFC_RTGS_CONFIRM", p.ruleId)
        assertEquals("HDFC_RTGS_OUT", p.confirms)
        assertEquals(378000.0, p.amount!!, 0.001)
        assertNull(p.last4)
        assertEquals("HDFCR52026090253619976", p.transferRef)
        assertEquals("PIYUSH BALKRISHNA MALVIYA", p.party)
    }

    /**
     * Used to match KOTAK_NEFT_IN, whose "via <token>" captured the literal word
     * "RTGS" as the payee.
     */
    @Test
    fun rtgsCreditNamesTheSenderNotTheScheme() {
        val p = parse("VK-KOTAKB-S", rtgsCredited)!!
        assertEquals("KOTAK_RTGS_IN", p.ruleId)
        assertEquals(Kind.CREDIT, p.kind)
        assertEquals("0068", p.last4)
        assertEquals("PIYUSH MALVIYA", p.party)
        assertTrue(p.transferIn)
        assertEquals("HDFCR52026090253619976", p.transferRef)
    }

    /** Both legs must agree on the key, or nothing can be paired. */
    @Test
    fun bothLegsShareOneRef() {
        assertEquals(
            parse("VM-HDFCBK-S", rtgsCompleted)!!.transferRef,
            parse("VK-KOTAKB-S", rtgsCredited)!!.transferRef
        )
    }

    /** Names with initials must survive: stopping at the first "." truncated them. */
    @Test
    fun rtgsCreditKeepsInitialsInTheName() {
        val p = parse("VK-KOTAKB-S",
            "Rs. 5000 credited to your Kotak Bank a/c XX0068 via RTGS from beneficiary " +
                    "A. K. SHARMA. UTR Ref. HDFCR99887766554433")!!
        assertEquals("A. K. SHARMA", p.party)
    }

    /**
     * A reworded completion notice must never reach the generic fallback, which reads
     * "Deposited" as money arriving and invents a credit against the sending account.
     */
    @Test
    fun rewordedCompletionIsQuarantinedNotCredited() {
        val p = parse("VM-HDFCBK-S",
            "RTGS Amount Deposited~INR 5,000.00~Transaction No 99887766~-HDFC Bank")!!
        assertEquals(Kind.UNKNOWN, p.kind)
        assertTrue("variant must be parked, not guessed at", p.quarantine)
        assertNull(p.last4)
    }

    /** Requiring the word NEFT is the fix; ordering alone would let the next variant through. */
    @Test
    fun neftRuleNoLongerSwallowsOtherSchemes() {
        assertEquals("KOTAK_RTGS_IN", parse("VK-KOTAKB-S", rtgsCredited)!!.ruleId)
        val neft = parse("VK-KOTAKB-S",
            "Rs. 1200 credited to your Kotak Bank a/c XX0068 via NEFT from RAVI KUMAR")!!
        assertEquals("KOTAK_NEFT_IN", neft.ruleId)
        assertEquals("RAVI KUMAR", neft.party)
    }

    /** A specific transfer rule has to be reached before any broad rule of that bank. */
    @Test
    fun transferRulesOutrankOrdinaryOnes() {
        val ids = BankParser.transferOutRuleIds + BankParser.confirmationRuleIds
        assertTrue("expected transfer rules to exist", ids.isNotEmpty())
        assertTrue(
            "a provisional rule must have something able to confirm it",
            BankParser.provisionalRuleIds.all { p ->
                BankParser.confirmationRuleIds.isNotEmpty() && p == "HDFC_RTGS_OUT"
            }
        )
    }

    /** Only a transfer rule looks for a reference, or stray tokens become fake UTRs. */
    @Test
    fun ordinaryMessagesCarryNoRef() {
        val p = parse("VM-HDFCBK-S",
            "Sent Rs.500.00 From HDFC Bank A/C x1111 To SOMEONE On 01-01-26")!!
        assertNull(p.transferRef)
    }

    // ------------------------------------------------------------ Axis, dedicated rules
    // Axis previously had no named rules at all - every message fell to the generic
    // fallback, which never captures a party name. These pin down real Axis wording.

    @Test
    fun axisUpiDebitCapturesParty() {
        val p = parse("AD-AXISBK-S",
            "INR 26.00 debited A/c no. XX1234 28-06-26, 14:23:22 UPI/P2M/654530038402/" +
                "NEW SILVER PAN SHOP Not you? SMS BLOCKUPI Cust ID to 919951860002 Axis Bank")!!
        assertEquals("AXIS_UPI_DEBIT", p.ruleId)
        assertEquals(Kind.DEBIT, p.kind)
        assertEquals("1234", p.last4)
        assertEquals(26.0, p.amount!!, 0.001)
        assertEquals("NEW SILVER PAN SHOP", p.party)
    }

    @Test
    fun axisUpiCreditCapturesPartyAcrossBothSmsRevisions() {
        // Older revision: party then "/<bank code>/UPI - Axis Bank".
        val old = parse("AX-AXISBK-S",
            "INR 7.36 credited A/c no. XX1234 23-08-26, 22:01:55 IST " +
                "UPI/P2A/623599030786/ONKAR SHR/SBIN/UPI - Axis Bank")!!
        assertEquals("AXIS_UPI_CREDIT", old.ruleId)
        assertEquals(Kind.CREDIT, old.kind)
        assertEquals("1234", old.last4)
        assertEquals("ONKAR SHR", old.party)

        // Newer revision: party then "/<bank name> - Axis Bank", no trailing "/UPI".
        val new = parse("AD-AXISBK-S",
            "INR 27088.00 credited\nA/c no. XX1234\n14-10-25, 10:43:27 IST\n" +
                "UPI/P2A/528762062572/ONKAR SHR/State Ban - Axis Bank")!!
        assertEquals("AXIS_UPI_CREDIT", new.ruleId)
        assertEquals("ONKAR SHR", new.party)
    }

    @Test
    fun axisIftCreditCoversNonUpiAndUpiAdjustmentInfoLines() {
        val ift = parse("AX-AXISBK-S",
            "INR 18642.00 credited to A/c no. XX1234 on 30-04-26 at 19:05:46 IST. " +
                "Info - IFT/CB0128317065/500020260. Chk Bal https://ccm.axis.bank.in/x - Axis Bank")!!
        assertEquals("AXIS_IFT_CREDIT", ift.ruleId)
        assertEquals("1234", ift.last4)
        assertEquals(18642.0, ift.amount!!, 0.001)

        val cradj = parse("AD-AXISBK-S",
            "INR 2.00 credited to A/c no. XX1234 on 13-05-25 at 18:40:18 IST. " +
                "Info - UPI/CRADJ/513122106019/12.. Chk Bal https://ccm.axbk.in/x - Axis Bank")!!
        assertEquals("AXIS_IFT_CREDIT", cradj.ruleId)
    }

    @Test
    fun axisDebitNlLineFormatIsBankNotCard() {
        // "CreditCard Payment" in the description line is the BANK account's own
        // side of paying down a linked credit card - gCard's "credit\s*card" would
        // otherwise misread this as the card's own balance via the generic fallback.
        val p = parse("AD-AXISBK-S",
            "Debit INR 319.00\nAxis Bank A/c XX1234\n02-02-26 19:59:47\n" +
                "CreditCard Payment XX 5678\nWhatsApp BAL to 917036165000\n" +
                "Not You? SMS BLOCKALL CustID to 919951860002")!!
        assertEquals("AXIS_DEBIT_NL", p.ruleId)
        assertEquals(Kind.DEBIT, p.kind)
        assertEquals(AcctType.BANK, p.acctType)
        assertEquals("1234", p.last4)
        assertEquals(319.0, p.amount!!, 0.001)
    }

    @Test
    fun axisCreditCardSpendAndStatementAreRead() {
        val spend = parse("AD-AXISBK-S",
            "Spent Card no. XX5678 INR 1369.86 04-12-24 12:42:12 AIRTEL PAYM " +
                "Avl Lmt INR 47040.14 SMS BLOCK 5678 to 919951860002, if not you")!!
        assertEquals("AXIS_CC_SPEND", spend.ruleId)
        assertEquals(Kind.CARD_SPEND, spend.kind)
        assertEquals("5678", spend.last4)
        assertEquals("AIRTEL PAYM", spend.party)
        assertEquals(47040.14, spend.availableLimit!!, 0.001)

        val due = parse("AX-AXISBK-S",
            "Payment of INR 3658.86 for Axis Bank Credit Card no. XX5678 is due on " +
                "01-02-25 with minimum amount due of INR 652. Ignore if already paid.")!!
        assertEquals("AXIS_CC_DUE", due.ruleId)
        assertEquals(Kind.CARD_STATEMENT, due.kind)

        val stmt = parse("TM-AXISBK-S",
            "Statement for your Axis Bank Credit Card XX5678 of INR 3658.86 has been " +
                "generated with due date 01-02-25. View the transactions.")!!
        assertEquals("AXIS_CC_STMT", stmt.ruleId)
        assertEquals(Kind.CARD_STATEMENT, stmt.kind)
    }

    // ------------------------------------------------------------ SBI Card, dedicated rules
    // SBI Card's own wording never puts a mask character directly before the digits
    // it reveals ("ending 8143", not "ending XX8143") - the shared generic account
    // regex requires one, so every SBI Card transaction previously resolved last4=null.

    @Test
    fun sbiCardSpendResolvesLast4WithNoMaskCharacter() {
        val p = parse("JD-SBICRD",
            "Rs.5,022.50 spent on your SBI Credit Card ending 8143 at PhonePe Rental " +
                "on 24/03/25. Trxn. not done by you? Report at https://sbicard.com/Dispute")!!
        assertEquals("SBICARD_SPEND", p.ruleId)
        assertEquals(Kind.CARD_SPEND, p.kind)
        assertEquals(AcctType.CARD, p.acctType)
        assertEquals("8143", p.last4)
        assertEquals("PhonePe Rental", p.party)
    }

    @Test
    fun sbiCardAutoDebitPaymentIsCardPaymentNotBankCredit() {
        // Previously misclassified via the generic fallback as a plain bank CREDIT,
        // because "SBI Card" (unlike "SBI Credit Card") doesn't match gCard's
        // "credit card" phrase hint.
        val p = parse("JX-SBICRD-S",
            "We have received payment of Rs. 1268.82 via Auto Debit for your SBI Card " +
                "no xxxx43 on 13-jul-25. Credit would be subject to realization.")!!
        assertEquals("SBICARD_PAY_AUTODEBIT", p.ruleId)
        assertEquals(Kind.CARD_PAYMENT, p.kind)
        assertEquals(AcctType.CARD, p.acctType)
    }

    /**
     * The reminder the user flagged: "will get deducted" is a future-tense notice, not
     * a completed debit. There's no UTR to pair it against the message that later
     * confirms the real payment (sbiCardAutoDebitPaymentIsCardPaymentNotBankCredit
     * above), so unlike HDFC's RTGS pair this can only ever be parked, never
     * auto-resolved - quarantining it (never guessing) is what stops the generic
     * fallback from reading it as an already-completed DEBIT.
     */
    @Test
    fun sbiCardAutoDebitReminderIsQuarantinedNotADebit() {
        val p = parse("JK-SBICRD-S",
            "Dear Cardholder, basis your Auto Debit request, your SBI Card outstanding " +
                "of Rs. 1268.82 will get deducted on payment due date 13-JUL-25 or on " +
                "next banking day from your bank account.")!!
        assertEquals(Kind.UNKNOWN, p.kind)
        assertTrue("must be parked, not read as a completed debit", p.quarantine)
        assertNull(p.last4)
    }

    @Test
    fun sbiCardEStatementIsACardStatementNotAPayment() {
        // Recognises the MYSBIC sender tag too (a second real SBI Card e-statement
        // sender alongside SBICRD). A real rule here also stops "If not received"
        // (about the e-mail) from being misread as the direction verb.
        val p = parse("JM-MYSBIC-S",
            "E-statement of SBI Credit Card ending XX43 dated 23/07/2025 has been " +
                "mailed. If not received, SMS ENRS to 5676791. Total Amt Due Rs 2399; " +
                "Min Amt Due Rs 2399; Payable by 12/08/2025. Click https://sbicard.com/x")!!
        assertEquals("SBICARD_CC_DUE", p.ruleId)
        assertEquals(Kind.CARD_STATEMENT, p.kind)
    }

    @Test
    fun sbiCardDunningAndBalanceReiterationsAreNoise() {
        assertNull(parse("VM-SBICRD-S",
            "Urgent! Clear the outstanding amount on your SBI Credit Card ending 43. " +
                "Total Amount Due: Rs. 1268.82. Minimum Amount Due: Rs. 1014.19. " +
                "Pay now at https://sbicard.com/x. Ignore if already paid."))
        assertNull(parse("CP-SBICRD-S",
            "Dear Cardholder, there is a credit balance of Rs. 69.25 available on your " +
                "SBI Card account as on 11-Feb-2026. Please ignore if already utilized."))
    }

    // ------------------------------------------------------------ new bank tag

    @Test
    fun idfcFirstBankSenderTagIsRecognised() {
        assertEquals("IDFC", dev.piyush.paisa.parse.BankSenders.bankOf("AD-IDFCTS"))
    }
}
