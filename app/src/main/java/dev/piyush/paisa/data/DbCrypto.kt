package dev.piyush.paisa.data

import android.content.Context
import net.zetetic.database.DatabaseErrorHandler
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File

/**
 * Turns an old plaintext database into an encrypted one, exactly once.
 *
 * Builds before the encryption work stored `paisa.db` in the clear. Wiping it
 * would throw away every review correction and manual balance the user typed,
 * so instead the file is copied through SQLCipher's own export and the plaintext
 * original is removed.
 */
object DbCrypto {

    /** The first bytes of every unencrypted SQLite file. An encrypted one is random. */
    private val PLAIN_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    private const val BACKUP_SUFFIX = ".plaintext-backup"
    private const val EXPORT_SUFFIX = ".encrypting"

    @Volatile private var nativeLoaded = false

    /** SQLCipher ships its own SQLite. Nothing here works until it is loaded. */
    @Synchronized
    fun loadNative() {
        if (nativeLoaded) return
        System.loadLibrary("sqlcipher")
        nativeLoaded = true
    }

    fun isPlaintext(file: File): Boolean {
        if (!file.isFile || file.length() < PLAIN_HEADER.size) return false
        val head = ByteArray(PLAIN_HEADER.size)
        file.inputStream().use { stream ->
            var read = 0
            while (read < head.size) {
                val n = stream.read(head, read, head.size - read)
                if (n <= 0) return false
                read += n
            }
        }
        return head.contentEquals(PLAIN_HEADER)
    }

    /**
     * Encrypts the database in place if it is still plaintext.
     *
     * Returns true when a database was converted. Safe to call on every start:
     * an already encrypted file, or no file at all, costs one header read.
     */
    fun encryptIfPlaintext(ctx: Context, dbName: String, passphrase: String): Boolean {
        val plain = ctx.getDatabasePath(dbName)
        val backup = File(plain.parentFile, dbName + BACKUP_SUFFIX)
        restoreIfInterrupted(plain, backup)
        if (!isPlaintext(plain)) return false

        // The passphrase has to be named inside the ATTACH statement, which takes
        // no bind arguments. DbKey builds it from a Base64 alphabet that cannot
        // contain a quote, and this check keeps that promise honest.
        require(!passphrase.contains('\'')) { "Passphrase must not contain a quote" }
        loadNative()

        val export = File(plain.parentFile, dbName + EXPORT_SUFFIX)
        export.delete()
        val db = SQLiteDatabase.openOrCreateDatabase(
            plain, "", null as SQLiteDatabase.CursorFactory?, null as DatabaseErrorHandler?
        )
        try {
            val schemaVersion = db.version
            db.rawExecSQL("ATTACH DATABASE '${export.absolutePath}' AS encrypted KEY '$passphrase'")
            db.rawExecSQL("SELECT sqlcipher_export('encrypted')")
            // sqlcipher_export copies the tables and the rows, but not the schema
            // version. Room reads that number to decide whether it still has to
            // create the tables, so losing it would make Room build tables that
            // are already there and crash on the next open.
            db.rawExecSQL("PRAGMA encrypted.user_version = $schemaVersion")
            db.rawExecSQL("DETACH DATABASE encrypted")
        } catch (e: Exception) {
            export.delete()
            throw e
        } finally {
            db.close()
        }

        // The journal files belong to the plaintext database. Left behind, they
        // would be read as part of the encrypted one.
        deleteJournals(plain)

        // Swap through a backup so a crash mid-move never leaves the app with no
        // database at all. restoreIfInterrupted picks up whatever state remains.
        if (!plain.renameTo(backup)) {
            export.delete()
            error("Could not set the plaintext database aside")
        }
        if (!export.renameTo(plain)) {
            backup.renameTo(plain)
            export.delete()
            error("Could not put the encrypted database in place")
        }
        backup.delete()
        return true
    }

    /** Removes a database file and the journal files that travel with it. */
    fun delete(file: File) {
        file.delete()
        deleteJournals(file)
    }

    /**
     * Puts the plaintext copy back if the swap above was cut short. The next call
     * to [encryptIfPlaintext] then simply tries again.
     */
    private fun restoreIfInterrupted(plain: File, backup: File) {
        if (!backup.isFile) return
        if (plain.exists()) backup.delete() else backup.renameTo(plain)
    }

    private fun deleteJournals(file: File) {
        File(file.path + "-wal").delete()
        File(file.path + "-shm").delete()
        File(file.path + "-journal").delete()
    }
}
