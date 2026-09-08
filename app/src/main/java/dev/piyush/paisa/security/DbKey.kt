package dev.piyush.paisa.security

import android.content.Context
import java.security.SecureRandom
import java.util.Base64

/**
 * The passphrase that unlocks the database.
 *
 * It is 32 random bytes, made once on this phone and never shown to anyone. It
 * is kept in [SecureStore], so on disk it exists only in a form the Android
 * Keystore has to unwrap.
 *
 * The text form is Base64 without padding. That alphabet has no quote character,
 * which keeps it safe to write into the one SQL statement that has to name it,
 * during the move from a plaintext database in [dev.piyush.paisa.data.DbCrypto].
 */
object DbKey {

    private const val NAME = "db_passphrase"
    private const val BYTES = 32

    /** Returns the passphrase, making one on first use. */
    @Synchronized
    fun passphrase(ctx: Context): String {
        val app = ctx.applicationContext
        SecureStore.read(app, NAME)?.let { return it }
        val fresh = mint()
        SecureStore.write(app, NAME, fresh)
        return fresh
    }

    /** Forgets the passphrase. Anything encrypted with it can no longer be read. */
    @Synchronized
    fun forget(ctx: Context) = SecureStore.reset(ctx.applicationContext)

    private fun mint(): String {
        val raw = ByteArray(BYTES)
        SecureRandom().nextBytes(raw)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
    }
}
