package com.focusguard.core.partner

import java.net.URLEncoder
import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object Totp {
    const val DIGITS = 6
    const val PERIOD_S = 30L
    const val SECRET_BYTES = 20
    const val ISSUER = "FocusGuard"

    fun step(timeMs: Long): Long = Math.floorDiv(Math.floorDiv(timeMs, 1000L), PERIOD_S)

    fun code(secret: ByteArray, step: Long, digits: Int = DIGITS): String {
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(secret, "HmacSHA1"))
        val hash = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array())
        val offset = hash[hash.size - 1].toInt() and 0x0F
        val binary = ((hash[offset].toInt() and 0x7F) shl 24) or
            ((hash[offset + 1].toInt() and 0xFF) shl 16) or
            ((hash[offset + 2].toInt() and 0xFF) shl 8) or
            (hash[offset + 3].toInt() and 0xFF)
        var modulus = 1
        repeat(digits) { modulus *= 10 }
        return (binary % modulus).toString().padStart(digits, '0')
    }

    fun matchStep(secret: ByteArray, code: String, timeMs: Long, after: Long = Long.MIN_VALUE, window: Int = 1): Long? {
        val clean = code.filter(Char::isDigit)
        if (clean.length != DIGITS || clean.length != code.trim().replace(" ", "").length) return null
        val now = step(timeMs)
        val candidates = listOf(now) + (1..window).flatMap { listOf(now - it, now + it) }
        return candidates.firstOrNull { it > after && constantTimeEquals(code(secret, it), clean) }
    }

    fun uri(secret: ByteArray, account: String): String {
        val label = "${enc(ISSUER)}:${enc(account)}"
        return "otpauth://totp/$label?secret=${Base32.encode(secret)}&issuer=${enc(ISSUER)}&algorithm=SHA1&digits=$DIGITS&period=$PERIOD_S"
    }

    private fun enc(text: String): String = URLEncoder.encode(text, Charsets.UTF_8).replace("+", "%20")

    fun constantTimeEquals(a: String, b: String): Boolean = MessageDigest.isEqual(a.encodeToByteArray(), b.encodeToByteArray())
}
