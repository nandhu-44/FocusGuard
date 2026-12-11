package com.focusguard.core.notify

object OneTimeCode {
    private val number = Regex("(?<![A-Za-z\\p{N}_])(?:\\p{N}{4,8}|\\p{N}{2,4}[ -]\\p{N}{2,4})(?![A-Za-z\\p{N}_])")

    private val word = Regex(
        listOf(
            "\\b(?:otp|pin|2fa|tan|mtan)\\b", "\\bcode", "passcode", "password", "verif", "one[- ]time", "two[- ]factor", "log[- ]?in", "sign[- ]?in",
            "authent", "security", "confirm", "c[oó]digo", "verificaci", "contraseña", "\\bclave\\b", "senha", "codice", "vérification",
            "mot de passe", "bestätigung", "passwort", "\\bkod", "sandi", "şifre", "doğrulama", "код", "пароль", "подтвержд", "कोड", "ओटीपी",
            "पासवर्ड", "验证码", "驗證碼", "校验码", "动态码", "認証", "確認コード", "인증", "비밀번호", "رمز", "كود", "التحقق", "xác minh", "mã xác", "รหัส",
        ).joinToString("|"),
        RegexOption.IGNORE_CASE,
    )

    fun inText(text: CharSequence): Boolean = number.containsMatchIn(text) && word.containsMatchIn(text)
}
