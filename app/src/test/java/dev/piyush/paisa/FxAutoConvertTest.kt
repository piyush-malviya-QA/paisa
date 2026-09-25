package dev.piyush.paisa

import androidx.test.core.app.ApplicationProvider
import dev.piyush.paisa.data.Fx
import dev.piyush.paisa.data.PaisaDb
import dev.piyush.paisa.data.Repo
import dev.piyush.paisa.data.Txn
import dev.piyush.paisa.net.FxRates
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A dollar charge has to land in the database already in rupees, so that every
 * balance, spend total and budget reads the right number without anyone touching it.
 * Run against a real database, with the rate lookup swapped for a fake.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FxAutoConvertTest {

    private lateinit var db: PaisaDb
    private val icici = "JX-ICICIT-S"
    private val t0 = System.currentTimeMillis() - 86_400_000L

    private val earlierSpend =
        "INR 500.00 spent using ICICI Bank Card XX7008 on 24-Sep-26 on SWIGGY. " +
            "Avl Limit: INR 1,15,447.57. If not you, call 1800 2662/SMS BLOCK 7008 to 9215676766."
    private val dollarSpend =
        "USD 23.60 spent using ICICI Bank Card XX7008 on 25-Sep-26 on ANTHROPIC* CLAU. " +
            "Avl Limit: INR 1,13,185.17. If not you, call 1800 2662/SMS BLOCK 7008 to 9215676766."

    private var lookups = 0
    private fun repo(rate: Double?) = Repo(
        ApplicationProvider.getApplicationContext(), db.dao()
    ) { _, _ -> lookups++; rate?.let { FxRates.RateQuote(it, "2026-09-24") } }

    @Before fun setUp() {
        db = PaisaDb.buildInMemoryForTest(ApplicationProvider.getApplicationContext())
        Repo.fxOfflineUntil = 0L
    }

    @After fun tearDown() = db.close()

    private suspend fun dollarRow(): Txn = db.dao().allAscNow().single { it.currency == "USD" }

    @Test
    fun theCardsOwnLimitDropIsUsedWhenItAgreesWithTheMarket() = runBlocking {
        val r = repo(95.88)
        r.ingest(icici, t0, earlierSpend)
        assertEquals(1, r.ingest(icici, t0 + 60_000, dollarSpend))

        val t = dollarRow()
        // 1,15,447.57 - 1,13,185.17: exactly what ICICI billed, markup and all.
        assertEquals(2262.40, t.amount!!, 0.001)
        assertEquals(23.60, t.originalAmount!!, 0.0)
        assertEquals(2262.40 / 23.60, t.fxRate!!, 1e-9)
        assertFalse(Fx.isUnconverted(t))
    }

    @Test
    fun theMarketRateIsUsedWithoutAnEarlierLimit() = runBlocking {
        val r = repo(95.88)
        r.ingest(icici, t0, dollarSpend)
        val t = dollarRow()
        assertEquals(2262.77, t.amount!!, 0.001)   // 23.60 * 95.88
        assertEquals(95.88, t.fxRate!!, 0.0)
    }

    @Test
    fun aLimitDropThatDisagreesWithTheMarketIsNotTrusted() = runBlocking {
        val r = repo(95.88)
        // Limit dropped far more than $23.60 could cost: something else moved it.
        r.ingest(icici, t0, earlierSpend.replace("1,15,447.57", "1,25,000.00"))
        r.ingest(icici, t0 + 60_000, dollarSpend)
        assertEquals(2262.77, dollarRow().amount!!, 0.001)
    }

    @Test
    fun offlineLeavesTheRowForTheNextPass() = runBlocking {
        repo(null).ingest(icici, t0, dollarSpend)
        val waiting = dollarRow()
        assertTrue(Fx.isUnconverted(waiting))
        assertEquals(23.60, waiting.amount!!, 0.0)

        // Back online - the next app open prices it.
        Repo.fxOfflineUntil = 0L
        assertEquals(1, repo(95.88).convertForeign())
        assertEquals(2262.77, dollarRow().amount!!, 0.001)
    }

    @Test
    fun aBurstWhileOfflineCostsOneLookup() = runBlocking {
        val r = repo(null)
        r.ingest(icici, t0, dollarSpend)
        r.ingest(icici, t0 + 60_000, dollarSpend.replace("23.60", "11.00"))
        assertEquals(1, lookups)
    }

    @Test
    fun aHandMadeConversionIsNeverOverwritten() = runBlocking {
        repo(null).ingest(icici, t0, dollarSpend)
        db.dao().updateTxn(Fx.convert(dollarRow(), "USD", 90.0))
        Repo.fxOfflineUntil = 0L
        assertEquals(0, repo(95.88).convertForeign())
        assertEquals(2124.0, dollarRow().amount!!, 0.001)
    }

    @Test
    fun rupeeMessagesNeverTouchTheNetwork() = runBlocking {
        repo(95.88).ingest(icici, t0, earlierSpend)
        assertEquals(0, lookups)
        assertEquals(500.0, db.dao().allAscNow().single().amount!!, 0.0)
    }
}
