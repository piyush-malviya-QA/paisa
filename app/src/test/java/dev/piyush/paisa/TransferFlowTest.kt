package dev.piyush.paisa

import androidx.test.core.app.ApplicationProvider
import dev.piyush.paisa.data.PaisaDb
import dev.piyush.paisa.data.Repo
import dev.piyush.paisa.data.STATUS_AWAITING_CONFIRMATION
import dev.piyush.paisa.data.STATUS_POSTED
import dev.piyush.paisa.data.STATUS_UNMATCHED_CONFIRMATION
import dev.piyush.paisa.data.Txn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The RTGS lifecycle, against a real database.
 *
 * The parser tests prove each message reads correctly on its own. What can still be
 * wrong here is everything between messages: a debit posted before the bank confirmed
 * it, a debit posted twice because two paths each thought they owned it, a pending
 * transfer left waiting forever, or two SMS arriving together and both winning. None
 * of that is visible without a database, and all of it is a wrong balance.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TransferFlowTest {

    private lateinit var db: PaisaDb
    private lateinit var repo: Repo

    private val hdfc = "VM-HDFCBK-S"
    private val kotak = "VK-KOTAKB-S"

    private val initiated =
        "RTGS txn initiated: Of Rs.378000 from your HDFC Bank A/c XX9554 using Online Banking. " +
                "Not you?Call 18002586161/SMS BLOCK OB to 7308080808"
    private val completed =
        "RTGS Money Deposited~INR 3,78,000.00~To PIYUSH BALKRISHNA MALVIYA~" +
                "Txn No: HDFCR52026090253619976~On 02-09-2026 at 06:41:26~-HDFC Bank"
    private val credited =
        "Rs. 378000 credited to your Kotak Bank a/c XX0068 via RTGS from beneficiary " +
                "PIYUSH MALVIYA. UTR Ref. HDFCR52026090253619976"

    private val t0 = 1_756_000_000_000L
    private val ref = "HDFCR52026090253619976"

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = PaisaDb.buildInMemoryForTest(ctx)
        repo = Repo(ctx, db.dao())
    }

    @After fun tearDown() = db.close()

    private suspend fun rows(): List<Txn> = db.dao().allAscNow()
    private suspend fun pending() = rows().filter { it.status == STATUS_AWAITING_CONFIRMATION }
    private suspend fun posted() = rows().filter { it.status == STATUS_POSTED }
    private suspend fun review() = rows().filter { it.needsReview }
    private suspend fun debitsOn(acct: String) =
        rows().filter { it.accountId == acct && it.kind == "DEBIT" && !it.needsReview }

    // ------------------------------------------------------------ the happy path

    @Test fun initiationAloneDoesNotMoveTheBalance() = runBlocking {
        repo.ingest(hdfc, t0, initiated)

        val p = pending().single()
        assertEquals("HDFC:9554", p.accountId)
        assertEquals(378000.0, p.amount!!, 0.001)
        assertTrue("must sit in review until the bank confirms", p.needsReview)
        assertNull("nothing to pair on until the completion arrives", p.transferRef)
        assertTrue("an unconfirmed transfer must not count", debitsOn("HDFC:9554").isEmpty())
    }

    @Test fun confirmationPostsTheDebitOnce() = runBlocking {
        repo.ingest(hdfc, t0, initiated)
        repo.ingest(hdfc, t0 + 60_000, completed)

        val d = posted().single()
        assertEquals("HDFC:9554", d.accountId)
        assertEquals(ref, d.transferRef)
        assertEquals("posts at the time it was confirmed", t0 + 60_000, d.ts)
        assertTrue("nothing left waiting", pending().isEmpty())
        assertTrue("and nothing left for the user to do", review().isEmpty())
    }

    /**
     * The receiving bank's credit carries the same UTR as the completion notice. A
     * duplicate check asking only "does this UTR exist" is true the moment that credit
     * lands, and the source debit would never post.
     */
    @Test fun destinationCreditBeforeConfirmationDoesNotBlockTheDebit() = runBlocking {
        repo.ingest(hdfc, t0, initiated)
        repo.ingest(kotak, t0 + 30_000, credited)
        repo.ingest(hdfc, t0 + 60_000, completed)

        assertEquals(1, debitsOn("HDFC:9554").size)
        assertEquals(ref, posted().single().transferRef)
        val credit = rows().single { it.kind == "CREDIT" }
        assertEquals("KOTAK:0068", credit.accountId)
        assertEquals("both legs carry the key that pairs them", ref, credit.transferRef)
    }

    // ------------------------------------------------------------ out of order and missing

    @Test fun confirmationBeforeInitiationStillReconciles() = runBlocking {
        repo.ingest(hdfc, t0, completed)
        assertEquals(1, rows().count { it.status == STATUS_UNMATCHED_CONFIRMATION })

        repo.ingest(hdfc, t0 + 60_000, initiated)

        assertEquals("one debit, not two", 1, debitsOn("HDFC:9554").size)
        assertEquals(ref, posted().single().transferRef)
        assertTrue("the parked confirmation is consumed", pending().isEmpty())
    }

    @Test fun confirmationWithoutInitiationWaitsForTheUser() = runBlocking {
        repo.ingest(hdfc, t0, completed)

        val r = review().single()
        assertEquals(STATUS_UNMATCHED_CONFIRMATION, r.status)
        assertNull("it names no account, so it cannot post itself", r.accountId)
        assertTrue(posted().isEmpty())
    }

    @Test fun initiationWithoutConfirmationStaysOutOfTheBalance() = runBlocking {
        repo.ingest(hdfc, t0, initiated)

        assertEquals(1, pending().size)
        assertTrue(posted().isEmpty())
        assertTrue(debitsOn("HDFC:9554").isEmpty())
    }

    // ------------------------------------------------------------ refusing to guess

    /**
     * The completion notice names no account, so with two transfers of one amount
     * waiting there is nothing to tell them apart. Clearing "the most recent" would
     * eventually clear the wrong one, and a wrong balance is worse than a review item.
     */
    @Test fun twoPendingOfTheSameAmountPostNeither() = runBlocking {
        repo.ingest(hdfc, t0, initiated)
        repo.ingest(hdfc, t0 + 5_000,
            "RTGS txn initiated: Of Rs.378000 from your HDFC Bank A/c XX7777 using Online Banking.")

        repo.ingest(hdfc, t0 + 60_000, completed)

        assertTrue("ambiguous: post nothing", posted().isEmpty())
        assertEquals("both are still waiting", 2, pending().size)
        assertEquals(1, rows().count { it.status == STATUS_UNMATCHED_CONFIRMATION })
    }

    @Test fun amountsThatDifferByPaiseDoNotMatch() = runBlocking {
        repo.ingest(hdfc, t0, initiated)
        repo.ingest(hdfc, t0 + 60_000,
            "RTGS Money Deposited~INR 3,78,000.50~To SOMEONE ELSE~Txn No: HDFCR11112222333344~" +
                    "On 02-09-2026 at 06:41:26~-HDFC Bank")

        assertTrue("100000.00 must never match 100000.50", posted().isEmpty())
        assertEquals(1, pending().size)
    }

    // ------------------------------------------------------------ duplicates and races

    @Test fun duplicateConfirmationLeavesNoStrayReviewRow() = runBlocking {
        repo.ingest(hdfc, t0, initiated)
        repo.ingest(hdfc, t0 + 60_000, completed)
        repo.ingest(hdfc, t0 + 60_000, completed)

        assertEquals(1, debitsOn("HDFC:9554").size)
        assertTrue("a re-delivered confirmation is not news", review().isEmpty())
    }

    /** A backfill replays messages that were already handled. */
    @Test fun replayingTheWholeSequenceChangesNothing() = runBlocking {
        listOf(initiated to t0, credited to t0 + 30_000, completed to t0 + 60_000)
            .forEach { (body, ts) -> repo.ingest(if (body == credited) kotak else hdfc, ts, body) }
        val first = rows().size

        listOf(initiated to t0, credited to t0 + 30_000, completed to t0 + 60_000)
            .forEach { (body, ts) -> repo.ingest(if (body == credited) kotak else hdfc, ts, body) }

        assertEquals("re-ingest must be a no-op", first, rows().size)
        assertEquals(1, debitsOn("HDFC:9554").size)
        assertTrue(review().isEmpty())
    }

    /**
     * Two SMS broadcasts are handled on separate coroutines. If the duplicate check is
     * a read taken before the write, both pass it and the account is debited twice.
     */
    @Test fun concurrentConfirmationsPostExactlyOneDebit() = runBlocking {
        repo.ingest(hdfc, t0, initiated)

        withContext(Dispatchers.Default) {
            (1..4).map { async { repo.ingest(hdfc, t0 + 60_000, completed) } }.awaitAll()
        }

        assertEquals("one confirmation may win, never several", 1, debitsOn("HDFC:9554").size)
        assertEquals(1, posted().size)
        assertTrue("and the losers file nothing", review().isEmpty())
    }

    @Test fun concurrentInitiationsEachStayPending() = runBlocking {
        withContext(Dispatchers.Default) {
            (1..4).map { async { repo.ingest(hdfc, t0, initiated) } }.awaitAll()
        }

        assertEquals("the same message is one transfer", 1, pending().size)
        assertTrue(posted().isEmpty())
    }

    // ------------------------------------------------------------ the other account

    /** A transfer to someone else has no matching credit here, and is ordinary spend. */
    @Test fun transferToAnotherPersonIsJustADebit() = runBlocking {
        repo.ingest(hdfc, t0, initiated)
        repo.ingest(hdfc, t0 + 60_000, completed)

        assertEquals(1, debitsOn("HDFC:9554").size)
        assertTrue("no credit leg exists on this phone", rows().none { it.kind == "CREDIT" })
    }

    // ------------------------------------------------------------ the whole chain

    /**
     * The three real messages, in order, all the way through to the numbers on the
     * home screen. Everything else here tests one link; this is the only test that
     * fails if the links don't join up.
     */
    @Test fun theRealSequenceEndsWithCorrectBalancesAndTotals() = runBlocking {
        repo.ingest(hdfc, t0, initiated)
        repo.ingest(kotak, t0 + 30_000, credited)
        repo.ingest(hdfc, t0 + 60_000, completed)

        val txns = db.dao().allAscNow()
        val accounts = db.dao().accountsNow()

        // Both accounts were found, and the money moved on both.
        val portfolio = dev.piyush.paisa.data.Portfolio.compute(accounts, txns, emptyList())
        val from = portfolio.banks.single { it.account.id == "HDFC:9554" }
        val into = portfolio.banks.single { it.account.id == "KOTAK:0068" }
        assertEquals("the sending account is debited", 1, from.snap.txnCount)
        assertEquals("the receiving account is credited", 1, into.snap.txnCount)

        // But it was the user's own money, so the month shows neither spending nor income.
        val month = dev.piyush.paisa.data.Insights.monthStart(t0)
        assertEquals(
            0.0,
            dev.piyush.paisa.data.Insights.spendInPeriod(txns, accounts, month),
            0.001
        )
        val ins = dev.piyush.paisa.data.Insights.compute(
            accounts, txns, t0 + 120_000, dev.piyush.paisa.data.PayeeCache()
        )
        assertEquals(0.0, ins.incomeThisMonth, 0.001)
        assertEquals(1, ins.internalTransfersExcluded)

        // And nothing is left for the user to deal with.
        assertTrue(review().isEmpty())
    }
}
