package com.focusguard.core.partner

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object Secrets {
    const val PIN_ITERATIONS = 120_000
    const val SALT_BYTES = 16
    const val PIN_LENGTH = 6
    private const val KEY_BITS = 256
    private const val RECOVERY_BYTES = 10
    private val random = SecureRandom()

    fun randomBytes(count: Int): ByteArray = ByteArray(count).also(random::nextBytes)

    fun isValidPin(pin: String): Boolean = pin.length == PIN_LENGTH && pin.all { it in '0'..'9' }

    fun hash(secret: String, salt: ByteArray, iterations: Int = PIN_ITERATIONS): ByteArray {
        val spec = PBEKeySpec(secret.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun matches(secret: String, salt: ByteArray, expected: ByteArray, iterations: Int = PIN_ITERATIONS): Boolean =
        MessageDigest.isEqual(hash(secret, salt, iterations), expected)

    fun newRecoveryCode(): String = Base32.encode(randomBytes(RECOVERY_BYTES)).chunked(4).joinToString("-")

    fun normalizeRecovery(code: String): String = code.uppercase()
        .filter { it.isLetterOrDigit() }
        .map {
            when (it) {
                '0' -> 'O'
                '1' -> 'I'
                '8' -> 'B'
                else -> it
            }
        }
        .joinToString("")

    fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    fun unb64(text: String): ByteArray? = try {
        Base64.getDecoder().decode(text)
    } catch (e: IllegalArgumentException) {
        null
    }
}
