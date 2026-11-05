package com.focusguard

import java.security.MessageDigest
import java.security.SecureRandom

/** Partner PIN: stored as "salt:sha256(salt + pin)". */
object Pin {
    fun hash(pin: String, salt: String = newSalt()): String = "$salt:${digest(salt, pin)}"

    fun verify(pin: String, stored: String?): Boolean {
        if (stored == null) return false
        val i = stored.indexOf(':')
        if (i <= 0) return false
        val expected = stored.substring(i + 1)
        val actual = digest(stored.substring(0, i), pin)
        return MessageDigest.isEqual(expected.toByteArray(), actual.toByteArray())
    }

    fun isValid(pin: String) = pin.length >= 4 && pin.all { it.isDigit() }

    private fun newSalt(): String {
        val b = ByteArray(8); SecureRandom().nextBytes(b)
        return b.joinToString("") { "%02x".format(it) }
    }

    private fun digest(salt: String, pin: String): String =
        MessageDigest.getInstance("SHA-256").digest((salt + pin).toByteArray())
            .joinToString("") { "%02x".format(it) }
}
