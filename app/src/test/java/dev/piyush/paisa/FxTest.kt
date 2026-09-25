package dev.piyush.paisa

import dev.piyush.paisa.data.*
import dev.piyush.paisa.net.FxRates
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.TimeZone

/**
 * "USD 23.60 spent using ICICI Bank Card XX7008" was stored as amount 23.6 and
 * counted as ₹23.60. Converting it has to rewrite the rupee amount every total
 * sums, from the printed figure, without ever compounding one rate on another.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FxTest {

    private fun usdRow(printed: Double = 23.60) = Txn(
        id = 7, smsKey = "k", accountId = "ICICI:7008:CARD", ts = 1_000L, kind = "CARD_SPEND",
        amount = printed, party = "ANTHROPIC* CLAU", ruleId = "ICICI_CC_SPEND1",
        statedBalance = null, availableLimit = 113185.17, currency = "USD",
        confidence = 0.6, needsReview = false, sender = "ICICIT", body = "b",
        originalAmount = printed
    )

    @Test
    fun aFreshForeignRowIsUnconverted() {
        assertTrue(Fx.isUnconverted(usdRow()))
        assertEquals(23.60, Fx.printed(usdRow())!!, 0.0)
    }

    @Test
    fun convertingWritesTheRupeeAmountAndKeepsThePrintedOne() {
        val c = Fx.convert(usdRow(), "USD", 95.88)
        assertEquals(2262.77, c.amount!!, 0.001)       // 23.60 * 95.88 = 2262.768
        assertEquals(23.60, c.originalAmount!!, 0.0)
        assertEquals(95.88, c.fxRate!!, 0.0)
        assertEquals("USD", c.currency)
        assertFalse(Fx.isUnconverted(c))
    }

    @Test
    fun repeatedChangesNeverCompound() {
        val usd = Fx.convert(usdRow(), "USD", 95.88)
        val eur = Fx.convert(usd, "EUR", 100.0)
        assertEquals("EUR restates the printed 23.60, not ₹2,262.77", 2360.0, eur.amount!!, 0.001)
        val again = Fx.convert(eur, "USD", 95.88)
        assertEquals(usd, again)
    }

    @Test
    fun backToRupeesRestoresThePrintedFigure() {
        val inr = Fx.convert(Fx.convert(usdRow(), "USD", 95.88), Fx.INR, null)
        assertEquals(23.60, inr.amount!!, 0.0)
        assertEquals(Fx.INR, inr.currency)
        assertNull(inr.originalAmount)
        assertNull(inr.fxRate)
    }

    @Test
    fun aRupeeRowCanBeMarkedForeign() {
        // A foreign charge the parser read as rupees: the number in amount is the printed one.
        val inrRow = usdRow().copy(currency = Fx.INR, originalAmount = null)
        val c = Fx.convert(inrRow, "GBP", 120.0)
        assertEquals(2832.0, c.amount!!, 0.001)
        assertEquals(23.60, c.originalAmount!!, 0.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun aForeignCurrencyNeedsARate() {
        Fx.convert(usdRow(), "USD", null)
    }

    @Test
    fun formatUsesTheCurrencysOwnMark() {
        assertEquals("$23.60", Fx.format("USD", 23.60))
        assertEquals("₹113,185.17", Fx.format("INR", 113185.17))
        assertEquals("-€5.00", Fx.format("EUR", -5.0))
    }

    @Test
    fun theCardLimitDropIsWhatTheBankBilled() {
        assertEquals(2262.40, Fx.chargedFromLimit(115447.57, 113185.17)!!, 0.001)
        assertNull("no drop, nothing to read", Fx.chargedFromLimit(113185.17, 113185.17))
        assertNull("a payment raised it", Fx.chargedFromLimit(100000.0, 113185.17))
        assertNull(Fx.chargedFromLimit(null, 113185.17))
        assertNull(Fx.chargedFromLimit(115447.57, null))
    }

    @Test
    fun autoRatePrefersTheCardsFigureWhenItIsPlausible() {
        // ₹2,262.40 billed for $23.60 is 95.86 - within a markup of the 95.88 market rate.
        assertEquals(2262.40 / 23.60, Fx.autoRate(23.60, 2262.40, 95.88)!!, 1e-9)
        // A drop worth 3x the market rate is not this charge.
        assertEquals(95.88, Fx.autoRate(23.60, 6800.0, 95.88)!!, 0.0)
        assertEquals(95.88, Fx.autoRate(23.60, null, 95.88)!!, 0.0)
        // No market rate: nothing to check the card's figure against, so wait.
        assertNull(Fx.autoRate(23.60, 2262.40, null))
    }

    @Test
    fun aConvertedCardSpendCountsInRupees() {
        val card = Account("ICICI:7008:CARD", "ICICI", "7008", TYPE_CARD, "ICICI card", creditLimit = 200000.0)
        val before = usdRow().copy(availableLimit = null)
        val after = Fx.convert(before, "USD", 95.88)
        val manual = ManualAnchor(1, card.id, 0L, 1000.0)
        val s0 = Balance.compute(card, listOf(before), manual)
        val s1 = Balance.compute(card, listOf(after), manual)
        assertEquals(23.60, s0.spentThisPeriod, 0.001)
        assertEquals(2262.77, s1.spentThisPeriod, 0.001)
        assertEquals(1000.0 + 2262.77, s1.balance!!, 0.001)
    }

    // ------------------------------------------------------------ rate source

    @Test
    fun parseReadsTheRateAndTheDayItIsFor() {
        val q = FxRates.parse("""{"amount":1.0,"base":"USD","date":"2026-09-18","rates":{"INR":95.88}}""")!!
        assertEquals(95.88, q.rate, 0.0)
        assertEquals("2026-09-18", q.date)
    }

    @Test
    fun parseRefusesAnythingElse() {
        assertNull(FxRates.parse("not json"))
        assertNull(FxRates.parse("""{"message":"not found"}"""))
        assertNull(FxRates.parse("""{"date":"2026-09-18","rates":{"INR":0}}"""))
        assertNull(FxRates.parse("""{"date":"2026-09-18","rates":{"EUR":1.1}}"""))
    }

    @Test
    fun urlAsksForTheTransactionsDay() {
        val ist = TimeZone.getTimeZone("Asia/Kolkata")
        // 2026-09-25 00:30 IST is still the 24th in UTC; the day is the user's own.
        val ts = 1_790_274_600_000L + 30 * 60_000L
        assertEquals(
            "https://api.frankfurter.dev/v1/2026-09-25?base=USD&symbols=INR",
            FxRates.url("usd", ts, now = ts + 86_400_000L, zone = ist)
        )
    }

    @Test
    fun aFutureDayAsksForTheLatest() {
        val now = 1_790_274_600_000L
        assertEquals(
            "https://api.frankfurter.dev/v1/latest?base=EUR&symbols=INR",
            FxRates.url("EUR", now + 3 * 86_400_000L, now = now)
        )
    }
}
