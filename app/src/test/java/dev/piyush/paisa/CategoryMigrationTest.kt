package dev.piyush.paisa

import android.database.sqlite.SQLiteDatabase
import dev.piyush.paisa.data.PaisaDb
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * MIGRATION_12_13 adds categories. It must leave every existing row exactly as it
 * was - uncategorised - and give category names a unique index.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CategoryMigrationTest {

    @Test
    fun existingRowsSurviveUncategorisedAndNamesAreUnique() {
        val raw = SQLiteDatabase.create(null)
        raw.execSQL("CREATE TABLE txns (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, amount REAL)")
        raw.execSQL("INSERT INTO txns (amount) VALUES (450.0)")

        PaisaDb.MIGRATION_12_13_SQL.forEach(raw::execSQL)

        raw.rawQuery("SELECT amount, categoryId FROM txns", null).use { c ->
            c.moveToFirst()
            assertEquals(450.0, c.getDouble(0), 0.0)
            assertTrue(c.isNull(1))
        }

        raw.execSQL("INSERT INTO categories (name, icon, sortOrder) VALUES ('Food', 'food', 0)")
        val dup = runCatching {
            raw.execSQL("INSERT INTO categories (name, icon, sortOrder) VALUES ('Food', 'tag', 1)")
        }
        assertTrue("category names are unique", dup.isFailure)

        raw.execSQL("INSERT INTO payee_categories (payeeKey, categoryId) VALUES ('swiggy', 1)")
        raw.execSQL("INSERT OR REPLACE INTO payee_categories (payeeKey, categoryId) VALUES ('swiggy', 2)")
        raw.rawQuery("SELECT COUNT(*), MAX(categoryId) FROM payee_categories", null).use { c ->
            c.moveToFirst()
            assertEquals("one rule per payee", 1, c.getInt(0))
            assertEquals(2, c.getInt(1))
        }
    }
}
