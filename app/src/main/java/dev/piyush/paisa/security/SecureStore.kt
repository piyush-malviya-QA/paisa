package dev.piyush.paisa.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * A small key/value store whose values are sealed with a key held by the phone.
 *
 * The sealing key is generated inside the Android Keystore. This process can ask
 * the Keystore to encrypt and decrypt, but it can never read the key itself, and
 * the key is bound to this app on this device. A copy of the preference file
 * pulled off the phone is therefore useless on its own.
 *
 * Jetpack's EncryptedSharedPreferences would do the same job, but that library is
 * deprecated, so the wrapping is done here directly. It is about forty lines.
 *
 * The key deliberately does not ask for a fingerprint. The SMS receiver has to
 * store a transaction while the app is locked, and a key that needed the user
 * present would drop those messages on the floor.
 */
object SecureStore {

    private const val PREFS = "paisa_secure"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "paisa_master_key"
    private const val TRANSFORM = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128
    private const val SEP = ":"

    /**
     * A value is on disk but the Keystore can no longer open it. This happens if
     * the secure hardware is reset, for example by a factory reset that left the
     * app data behind. The value is gone for good, so callers must start over.
     */
    class Unreadable(cause: Throwable) : Exception("Sealed value could not be opened", cause)

    /** Returns the stored value, or null if nothing was ever stored under [name]. */
    @Synchronized
    fun read(ctx: Context, name: String): String? {
        val sealed = prefs(ctx).getString(name, null) ?: return null
        try {
            val parts = sealed.split(SEP)
            check(parts.size == 2) { "Sealed value is malformed" }
            val iv = Base64.getDecoder().decode(parts[0])
            val body = Base64.getDecoder().decode(parts[1])
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(TAG_BITS, iv))
            return String(cipher.doFinal(body), Charsets.UTF_8)
        } catch (e: Exception) {
            throw Unreadable(e)
        }
    }

    /**
     * Seals [value] and waits for it to reach disk. The wait matters: the database
     * passphrase is written here just before it is used, and a passphrase that
     * never landed would lock the user out of their own database.
     */
    @Synchronized
    fun write(ctx: Context, name: String, value: String) {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, masterKey())
        val body = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val encoder = Base64.getEncoder()
        val sealed = encoder.encodeToString(cipher.iv) + SEP + encoder.encodeToString(body)
        prefs(ctx).edit().putString(name, sealed).commit()
    }

    /** Drops the sealing key and every value under it. Used only to recover. */
    @Synchronized
    fun reset(ctx: Context) {
        prefs(ctx).edit().clear().commit()
        runCatching { keystore().deleteEntry(ALIAS) }
        cachedKey = null
    }

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun keystore(): KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    // The sealing key never changes for the life of the install, but every read
    // and write used to re-open the Keystore and fetch the entry over IPC. Each
    // PIN attempt does three of those. Hold the key once it is known; reset()
    // clears it when the whole store is torn down.
    @Volatile private var cachedKey: SecretKey? = null

    private fun masterKey(): SecretKey {
        cachedKey?.let { return it }
        val existing = keystore().getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey.also { cachedKey = it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .setUserAuthenticationRequired(false)
                .build()
        )
        return generator.generateKey().also { cachedKey = it }
    }
}
