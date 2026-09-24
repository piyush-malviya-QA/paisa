package dev.piyush.paisa

import android.database.sqlite.SQLiteDatabase
import dev.piyush.paisa.data.PaisaDb
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * `raw_log` had no dedup key at all, so every foreground re-running `backfill()`
 * since app setup (the cutoff never advances) appended a fresh "already recorded"
 * row for every message already logged - the same message piled up in the log
 * once per app open. MIGRATION_10_11 collapses what already piled up on an
 * existing install, then a unique index on (sender, body) stops it happening
 * again, the same fix `txns.smsKey` already applies to transactions.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RawLogMigrationTest {

    @Test
    fun migrationDropsDuplicatesAndKeepsTheEarliestRow() {
        val raw = SQLiteDatabase.create(null)
        raw.execSQL(
            "CREATE TABLE raw_log (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "ts INTEGER NOT NULL, sender TEXT NOT NULL, body TEXT NOT NULL, outcome TEXT NOT NULL)"
        )
        // The live SmsReceiver ingest lands first and stores the transaction.
        raw.execSQL(
            "INSERT INTO raw_log (ts, sender, body, outcome) VALUES " +
                "(1000, 'HDFCBK', 'Rs.500 debited', 'saved: debit of Rs.500')"
        )
        // Every foreground since re-runs backfill() over the same message, each
        // time appending another "already recorded" row for it.
        raw.execSQL(
            "INSERT INTO raw_log (ts, sender, body, outcome) VALUES " +
                "(1005, 'HDFCBK', 'Rs.500 debited', 'already recorded')"
        )
        raw.execSQL(
            "INSERT INTO raw_log (ts, sender, body, outcome) VALUES " +
                "(1010, 'HDFCBK', 'Rs.500 debited', 'already recorded')"
        )
        // A different, genuine message must survive untouched.
        raw.execSQL(
            "INSERT INTO raw_log (ts, sender, body, outcome) VALUES " +
                "(2000, 'ICICIB', 'Rs.200 credited', 'saved: credit of Rs.200')"
        )

        PaisaDb.MIGRATION_10_11_SQL.forEach(raw::execSQL)

        raw.rawQuery(
            "SELECT sender, body, outcome FROM raw_log ORDER BY id", null
        ).use { c ->
            assertEquals("one row per (sender, body), not one per re-scan", 2, c.count)
            c.moveToFirst()
            assertEquals("HDFCBK", c.getString(0))
            assertEquals("saved: debit of Rs.500", c.getString(2))
            c.moveToNext()
            assertEquals("ICICIB", c.getString(0))
        }
        // The index the entity declares has to exist, or Room refuses to open the db.
        raw.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='index' AND name=?",
            arrayOf("index_raw_log_sender_body")
        ).use { assertEquals(1, it.count) }
        raw.close()
    }

    @Test
    fun theUniqueIndexRejectsAFutureDuplicateInsert() {
        val raw = SQLiteDatabase.create(null)
        raw.execSQL(
            "CREATE TABLE raw_log (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "ts INTEGER NOT NULL, sender TEXT NOT NULL, body TEXT NOT NULL, outcome TEXT NOT NULL)"
        )
        PaisaDb.MIGRATION_10_11_SQL.forEach(raw::execSQL)

        raw.execSQL(
            "INSERT OR IGNORE INTO raw_log (ts, sender, body, outcome) VALUES " +
                "(1000, 'HDFCBK', 'Rs.500 debited', 'saved: debit of Rs.500')"
        )
        // A later backfill re-processing the same message must no-op, not add a row.
        raw.execSQL(
            "INSERT OR IGNORE INTO raw_log (ts, sender, body, outcome) VALUES " +
                "(1005, 'HDFCBK', 'Rs.500 debited', 'already recorded')"
        )

        raw.rawQuery("SELECT COUNT(*) FROM raw_log", null).use {
            it.moveToFirst()
            assertEquals(1, it.getInt(0))
        }
        raw.close()
    }
}
