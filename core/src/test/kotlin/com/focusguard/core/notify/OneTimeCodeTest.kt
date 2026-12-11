package com.focusguard.core.notify

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OneTimeCodeTest {
    @Test fun codesInManyLanguagesAreRecognised() {
        listOf(
            "123456 is your Instagram code",
            "Use 482913 to verify your account",
            "G-482913 is your Google verification code.",
            "Your WhatsApp code: 123-456",
            "OTP for login is 9312",
            "Ihre TAN lautet 739201",
            "Tu código de verificación es 4821",
            "Ваш код: 5521",
            "验证码384920，5分钟内有效",
            "आपका ओटीपी 6612 है",
            "Sign in code 1234 5678",
            "Use 482913 to log-in",
            "Log in with 5521",
        ).forEach { assertTrue(OneTimeCode.inText(it), it) }
    }

    @Test fun ordinaryNotificationsAreNotCodes() {
        listOf(
            "1234 new likes on your reel",
            "Your code review is ready",
            "Live now: the best moments",
            "Meet at 10:30 for code club",
            "You have 3 new messages",
            "user_4821 sent you a code",
            "",
        ).forEach { assertFalse(OneTimeCode.inText(it), it) }
    }
}
