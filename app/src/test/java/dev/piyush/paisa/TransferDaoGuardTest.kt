package dev.piyush.paisa

import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import dev.piyush.paisa.data.PaisaDb
import dev.piyush.paisa.data.STATUS_AWAITING_CONFIRMATION
import dev.piyush.paisa.data.STATUS_ORDINARY
import dev.piyush.paisa.data.STATUS_POSTED
import dev.piyush.paisa.data.Txn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The guards themselves, exercised directly.
 *
 * Each of these is a single statement precisely so that a check and the write it
 * protects cannot be separated in time. Testing them through the parser would only
 * reach the paths today's rules happen to produce; the guards have to hold for the
 * rules that get added later too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TransferDaoGuardTest {

    private lateinit var db: PaisaDb
    private val outIds = setOf("HDFC_RTGS_OUT")
    private val ref = "HDFCR52026090253619976"
    private val t0 = 1_756_000_000_000L

    @Before fun setUp() {
        db = PaisaDb.buildInMemoryForTest(ApplicationProvider.getApplicationContext())
    }

    @After fun tearDown() = db.close()

    private fun row(
        key: String, status: String = STATUS_AWAITING_CONFIRMATION,
        needsReview: Boolean = true, amount: Double = 378000.0, ts: Long = t0,
        ruleId: String? = "HDFC_RTGS_OUT", transferRef: String? = null
    ) = Txn(
        smsKey = key, accountId = "HDFC:9554", ts = ts, kind = "DEBIT", amount = amount,
        party = null, ruleId = ruleId, statedBalance = null, availableLimit = null,
        currency = "INR", confidence = 1.0, needsReview = needsReview, sender = "VM-HDFCBK-S",
        body = key, status = status, transferRef = transferRef
    )

    // ------------------------------------------------------------ money comparison

    @Test fun candidatesMatchOnRoundedPaiseNotATolerance() = runBlocking {
        db.dao().addTxn(row("a", amount = 100000.00))

        assertEquals(1, db.dao().awaitingConfirmation("HDFC_RTGS_OUT", 10_000_000L, t0 - 1, t0 + 1).size)
        assertTrue("half a rupee apart is not the same transfer",
            db.dao().awaitingConfirmation("HDFC_RTGS_OUT", 10_000_050L, t0 - 1, t0 + 1).isEmpty())
    }

    /** Doubles do not hold 1234.56 exactly; rounding to paise is what makes it comparable. */
    @Test fun awkwardDecimalsStillMatch() = runBlocking {
        db.dao().addTxn(row("a", amount = 1234.56))
        assertEquals(1, db.dao().awaitingConfirmation("HDFC_RTGS_OUT", 123_456L, t0 - 1, t0 + 1).size)
    }

    // ------------------------------------------------------------ the out-leg question

    /**
     * Both legs of a transfer print the same UTR. Asking "does this UTR exist" is
     * therefore true for every successful transfer, and would stop the debit posting.
     */
    @Test fun theReceivingLegIsNotASourceDebit() = runBlocking {
        db.dao().addTxn(
            row("credit", status = STATUS_ORDINARY, needsReview = false,
                ruleId = "KOTAK_RTGS_IN", transferRef = ref)
        )
        assertFalse("a credit is not an outgoing leg", db.dao().outLegExists(ref, outIds))
    }

    @Test fun aSourceDebitIsFound() = runBlocking {
        db.dao().addTxn(
            row("debit", status = STATUS_POSTED, needsReview = false, transferRef = ref)
        )
        assertTrue(db.dao().outLegExists(ref, outIds))
    }

    /** A hidden row must not keep blocking the transfer it no longer represents. */
    @Test fun aRemovedLegDoesNotCount() = runBlocking {
        db.dao().addTxn(
            row("debit", status = STATUS_POSTED, needsReview = false, transferRef = ref)
                .copy(excluded = true)
        )
        assertFalse(db.dao().outLegExists(ref, outIds))
    }

    // ------------------------------------------------------------ posting is conditional

    @Test fun postPendingRefusesARowThatIsNoLongerPending() = runBlocking {
        val id = db.dao().addTxn(row("a"))
        assertEquals(1, db.dao().postPending(id, ref, t0 + 60_000, outIds))
        assertEquals("the second attempt changes nothing", 0,
            db.dao().postPending(id, ref, t0 + 60_000, outIds))

        val posted = db.dao().allAscNow().single()
        assertEquals(STATUS_POSTED, posted.status)
        assertEquals(ref, posted.transferRef)
        assertEquals("posts at the confirmation time", t0 + 60_000, posted.ts)
        assertFalse(posted.needsReview)
    }

    /** Two pending rows, one UTR: the second must not also be posted against it. */
    @Test fun oneUtrPostsOnlyOneDebit() = runBlocking {
        val first = db.dao().addTxn(row("a"))
        val second = db.dao().addTxn(row("b", ts = t0 + 1))

        assertEquals(1, db.dao().postPending(first, ref, t0 + 60_000, outIds))
        assertEquals("that UTR is spent", 0, db.dao().postPending(second, ref, t0 + 60_000, outIds))
    }

    @Test fun concurrentPostsOfOnePendingRowLeaveOneWinner() = runBlocking {
        val id = db.dao().addTxn(row("a"))

        val results = withContext(Dispatchers.Default) {
            (1..6).map { async { db.dao().postPending(id, ref, t0 + 60_000, outIds) } }.awaitAll()
        }

        assertEquals("exactly one caller may change the row", 1, results.count { it == 1 })
        assertEquals(1, db.dao().allAscNow().count { it.status == STATUS_POSTED })
    }

    // ------------------------------------------------------------ the conditional insert

    private suspend fun insertLeg(key: String) = db.dao().insertDebitIfNoOutLeg(
        smsKey = key, accountId = "HDFC:9554", ts = t0, kind = "DEBIT", amount = 378000.0,
        party = null, ruleId = "HDFC_RTGS_OUT", statedBalance = null, availableLimit = null,
        currency = "INR", confidence = 1.0, needsReview = false, sender = "VM-HDFCBK-S",
        body = key, status = STATUS_ORDINARY, ref = ref, outRuleIds = outIds
    )

    @Test fun aSecondAlertForOneTransferInsertsNothing() = runBlocking {
        assertTrue("first one lands", insertLeg("first") > 0)
        assertEquals("the same transfer, told twice", -1L, insertLeg("second"))
        assertEquals(1, db.dao().allAscNow().size)
    }

    /**
     * A check taken before the insert would let both callers through, and the account
     * would be debited twice for one transfer.
     */
    @Test fun concurrentAlertsInsertExactlyOneDebit() = runBlocking {
        withContext(Dispatchers.Default) {
            (1..6).map { i -> async { insertLeg("alert$i") } }.awaitAll()
        }
        assertEquals(1, db.dao().allAscNow().size)
    }

    // ------------------------------------------------------------ claiming a parked notice

    @Test fun onlyOneWorkerClaimsAParkedConfirmation() = runBlocking {
        val id = db.dao().addTxn(
            row("confirm", status = dev.piyush.paisa.data.STATUS_UNMATCHED_CONFIRMATION,
                needsReview = true, ruleId = "HDFC_RTGS_CONFIRM", transferRef = ref)
                .copy(accountId = null)
        )

        val claims = withContext(Dispatchers.Default) {
            (1..6).map { async { db.dao().claimUnmatchedConfirmation(id) } }.awaitAll()
        }

        assertEquals(1, claims.count { it == 1 })
    }

    // ------------------------------------------------------------ the migration itself

    /**
     * Runs the statements that actually ship. Existing rows must land on ORDINARY:
     * POSTED promises "not in review, and has a ref", which no row written before
     * this version can honour.
     */
    @Test fun migrationAddsColumnsAndLeavesOldRowsOrdinary() {
        val raw = SQLiteDatabase.create(null)
        raw.execSQL("CREATE TABLE txns (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "smsKey TEXT NOT NULL, needsReview INTEGER NOT NULL)")
        raw.execSQL("INSERT INTO txns (smsKey, needsReview) VALUES ('old-review', 1)")
        raw.execSQL("INSERT INTO txns (smsKey, needsReview) VALUES ('old-done', 0)")

        PaisaDb.MIGRATION_9_10_SQL.forEach(raw::execSQL)

        raw.rawQuery("SELECT smsKey, needsReview, status, transferRef FROM txns ORDER BY id", null)
            .use { c ->
                assertEquals(2, c.count)
                while (c.moveToNext()) {
                    assertEquals(STATUS_ORDINARY, c.getString(2))
                    assertTrue("no ref for a row written before there were refs", c.isNull(3))
                }
            }
        // The index the entity declares has to exist, or Room refuses to open the db.
        raw.rawQuery("SELECT name FROM sqlite_master WHERE type='index' AND name=?",
            arrayOf("index_txns_transferRef")).use { assertEquals(1, it.count) }
        raw.close()
    }
}
