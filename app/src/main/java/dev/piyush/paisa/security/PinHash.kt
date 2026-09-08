package dev.piyush.paisa.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Turns a PIN into something that is safe to keep.
 *
 * The PIN itself is never stored. What is stored is a slow hash of it with a
 * random salt, so two people who pick the same PIN get different records, and
 * reading the record back does not hand anyone the PIN.
 *
 * The work factor is deliberately high. A four digit PIN has only ten thousand
 * values, so the only real defence is making each guess expensive. The lockout
 * in [AttemptLimiter] handles the rest.
 */
object PinHash {

    const val MIN_LENGTH = 4
    const val MAX_LENGTH = 12

    private const val ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val SEP = ":"

    fun isAcceptable(pin: String): Boolean =
        pin.length in MIN_LENGTH..MAX_LENGTH && pin.all { it in '0'..'9' }

    /** Builds the stored form. It holds the work factor, the salt and the hash. */
    fun record(pin: String): String {
        val salt = ByteArray(SALT_BYTES)
        SecureRandom().nextBytes(salt)
        val encoder = Base64.getEncoder()
        return listOf(
            ITERATIONS.toString(),
            encoder.encodeToString(salt),
            encoder.encodeToString(derive(pin, salt, ITERATIONS))
        ).joinToString(SEP)
    }

    /**
     * True when [pin] is the one [record] was built from. A record that is
     * damaged or from some other version simply does not match.
     */
    fun matches(pin: String, record: String): Boolean {
        val parts = record.split(SEP)
        if (parts.size != 3) return false
        return try {
            val iterations = parts[0].toInt()
            val decoder = Base64.getDecoder()
            val salt = decoder.decode(parts[1])
            val expected = decoder.decode(parts[2])
            // Compares in constant time, so a wrong PIN cannot be narrowed down
            // by how long the check took.
            MessageDigest.isEqual(derive(pin, salt, iterations), expected)
        } catch (e: Exception) {
            false
        }
    }

    private fun derive(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, KEY_BITS)
        try {
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
