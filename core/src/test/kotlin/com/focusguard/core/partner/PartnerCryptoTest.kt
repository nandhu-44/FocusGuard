package com.focusguard.core.partner

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PartnerCryptoTest {
    private val rfcSecret = "12345678901234567890".encodeToByteArray()

    @Test fun base32MatchesRfc4648() {
        val vectors = listOf("" to "", "f" to "MY", "fo" to "MZXQ", "foo" to "MZXW6", "foob" to "MZXW6YQ", "fooba" to "MZXW6YTB", "foobar" to "MZXW6YTBOI")
        vectors.forEach { (plain, encoded) ->
            assertEquals(encoded, Base32.encode(plain.encodeToByteArray()))
            assertContentEquals(plain.encodeToByteArray(), Base32.decode(encoded))
        }
        assertContentEquals("foobar".encodeToByteArray(), Base32.decode("mzxw 6ytb-oi======"))
        assertNull(Base32.decode("MZXW1"))
    }

    @Test fun totpMatchesRfc6238Sha1() {
        val vectors = listOf(
            59L to "94287082", 1_111_111_109L to "07081804", 1_111_111_111L to "14050471",
            1_234_567_890L to "89005924", 2_000_000_000L to "69279037", 20_000_000_000L to "65353130",
        )
        vectors.forEach { (seconds, code) ->
            assertEquals(code, Totp.code(rfcSecret, Totp.step(seconds * 1000), digits = 8))
            assertEquals(code.takeLast(6), Totp.code(rfcSecret, Totp.step(seconds * 1000)))
        }
        assertEquals(-1, Totp.step(-1))
    }

    @Test fun codesAreAcceptedOneStepEitherSideAndOnlyOnce() {
        val t = 1_234_567_890_000L
        val now = Totp.step(t)
        val current = Totp.code(rfcSecret, now)
        assertEquals(now, Totp.matchStep(rfcSecret, current, t))
        assertEquals(now - 1, Totp.matchStep(rfcSecret, Totp.code(rfcSecret, now - 1), t))
        assertEquals(now + 1, Totp.matchStep(rfcSecret, Totp.code(rfcSecret, now + 1), t))
        assertNull(Totp.matchStep(rfcSecret, Totp.code(rfcSecret, now - 2), t))
        assertNull(Totp.matchStep(rfcSecret, current, t, after = now))
        assertEquals(now, Totp.matchStep(rfcSecret, current.chunked(3).joinToString(" "), t))
        assertNull(Totp.matchStep(rfcSecret, "12a456", t))
        assertNull(Totp.matchStep(rfcSecret, "12345", t))
        assertTrue(Totp.constantTimeEquals("123456", "123456"))
        assertFalse(Totp.constantTimeEquals("123456", "123457"))
    }

    @Test fun otpauthUriFollowsTheKeyUriFormat() {
        val uri = Totp.uri(rfcSecret, "Pixel 9")
        assertEquals(
            "otpauth://totp/FocusGuard:Pixel%209?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=FocusGuard&algorithm=SHA1&digits=6&period=30",
            uri,
        )
    }

    @Test fun pinsAndRecoveryCodesAreStoredAsSaltedHashes() {
        assertTrue(Secrets.isValidPin("042917"))
        assertFalse(Secrets.isValidPin("4291"))
        assertFalse(Secrets.isValidPin("04291a"))
        val salt = Secrets.randomBytes(Secrets.SALT_BYTES)
        val hash = Secrets.hash("042917", salt, iterations = 1_000)
        assertEquals(32, hash.size)
        assertTrue(Secrets.matches("042917", salt, hash, iterations = 1_000))
        assertFalse(Secrets.matches("042918", salt, hash, iterations = 1_000))
        val code = Secrets.newRecoveryCode()
        assertTrue(Regex("[A-Z2-7]{4}(-[A-Z2-7]{4}){3}").matches(code), code)
        assertEquals("ABCDEFGHOIBB", Secrets.normalizeRecovery("abcd-efgh 0 1 8b"))
        assertContentEquals(salt, Secrets.unb64(Secrets.b64(salt)))
        assertNull(Secrets.unb64("%%%"))
    }
}
