package ca.stefanm.ibus.gui.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * PBKDF2-HMAC-SHA256 PIN hashing and constant-time verification for HMI lock (#70).
 *
 * Raw PINs are never persisted or logged; only the random salt and derived key are stored.
 */
object PinHasher {

    const val MIN_PIN_LENGTH = 4
    const val MAX_PIN_LENGTH = 12

    private const val ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val SALT_BYTES = 16
    private const val KEY_LENGTH_BITS = 256
    private const val ITERATIONS = 120_000

    private val secureRandom = SecureRandom()

    data class HashedPin(
        val saltBase64: String,
        val hashBase64: String,
    )

    /** Returns a human-readable validation error, or `null` if [pin] is a valid numeric PIN. */
    fun validatePinFormat(pin: String): String? {
        if (pin.length < MIN_PIN_LENGTH) {
            return "PIN must be at least $MIN_PIN_LENGTH digits"
        }
        if (pin.length > MAX_PIN_LENGTH) {
            return "PIN must be at most $MAX_PIN_LENGTH digits"
        }
        if (!pin.all { it.isDigit() }) {
            return "PIN must contain digits only"
        }
        return null
    }

    fun hash(pin: String, salt: ByteArray = randomSalt()): HashedPin {
        val derived = deriveKey(pin, salt)
        val encoder = Base64.getEncoder()
        return HashedPin(
            saltBase64 = encoder.encodeToString(salt),
            hashBase64 = encoder.encodeToString(derived),
        )
    }

    fun verify(pin: String, saltBase64: String, hashBase64: String): Boolean {
        if (pin.isEmpty() || saltBase64.isBlank() || hashBase64.isBlank()) return false
        val decoder = Base64.getDecoder()
        val salt = runCatching { decoder.decode(saltBase64.trim()) }.getOrNull() ?: return false
        val expected = runCatching { decoder.decode(hashBase64.trim()) }.getOrNull() ?: return false
        if (salt.isEmpty() || expected.isEmpty()) return false
        val actual = deriveKey(pin, salt)
        return MessageDigest.isEqual(expected, actual)
    }

    private fun randomSalt(): ByteArray = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }

    private fun deriveKey(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, KEY_LENGTH_BITS)
        return try {
            SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
