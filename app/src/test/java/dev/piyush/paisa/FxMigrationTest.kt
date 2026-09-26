package dev.piyush.paisa

import android.database.sqlite.SQLiteDatabase
import dev.piyush.paisa.data.PaisaDb
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A card charge made in dollars was stored with its printed figure in `amount`, and
 * counted as rupees. MIGRATION_11_12 copies that figure into `originalAmount` for
 * every foreign row already stored, so it shows as "not converted" instead of
 * silently passing for rupees - and leaves rupee rows untouched.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FxMigrationTest {

    @Test
    fun foreignRowsKeepTheirPrintedFigureAndRupeeRowsAreUntouched() {
        val raw = SQLiteDatabase.create(null)
        raw.execSQL(
            "CREATE TABLE txns (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "amount REAL, currency TEXT NOT NULL)"
        )
        raw.execSQL("INSERT INTO txns (amount, currency) VALUES (23.6, 'USD')")
        raw.execSQL("INSERT INTO txns (amount, currency) VALUES (500.0, 'INR')")

        PaisaDb.MIGRATION_11_12_SQL.forEach(raw::execSQL)

        raw.rawQuery("SELECT amount, originalAmount, fxRate FROM txns ORDER BY id", null).use { c ->
            c.moveToFirst()
            assertEquals(23.6, c.getDouble(0), 0.0)
            assertEquals(23.6, c.getDouble(1), 0.0)
            assertTrue("not converted yet", c.isNull(2))
            c.moveToNext()
            assertEquals(500.0, c.getDouble(0), 0.0)
            assertTrue(c.isNull(1))
            assertTrue(c.isNull(2))
        }
        raw.close()
    }
}
