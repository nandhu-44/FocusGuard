package com.focusguard.core.policy

object Essentials {
    val SYSTEM = setOf(
        "android", "com.android.systemui", "com.android.phone", "com.android.server.telecom", "com.android.incallui",
        "com.android.emergency", "com.google.android.apps.safetyhub", "com.android.cellbroadcastreceiver",
        "com.google.android.cellbroadcastreceiver", "com.android.stk", "com.android.vpndialogs",
        "com.google.android.gms", "com.google.android.gsf", "com.google.android.marvin.talkback",
        "com.android.permissioncontroller", "com.google.android.permissioncontroller",
        "com.android.packageinstaller", "com.google.android.packageinstaller", "com.samsung.android.packageinstaller",
    )

    val SETTINGS = setOf(
        "com.android.settings", "com.android.settings.intelligence", "com.google.android.settings.intelligence",
        "com.miui.securitycenter", "com.android.systemui.accessibility.accessibilitymenu",
    )

    val PHONE = setOf(
        "com.android.dialer", "com.google.android.dialer", "com.samsung.android.dialer",
        "com.android.contacts", "com.google.android.contacts", "com.samsung.android.app.contacts",
    )

    val MESSAGES = setOf(
        "com.google.android.apps.messaging", "com.android.mms", "com.samsung.android.messaging", "com.android.messaging",
    )

    val CAMERAS = setOf(
        "com.android.camera", "com.android.camera2", "com.google.android.GoogleCamera", "com.sec.android.app.camera",
        "com.samsung.android.camera", "com.motorola.camera3", "com.huawei.camera", "com.oppo.camera", "com.oneplus.camera",
        "com.asus.camera", "com.sonyericsson.android.camera", "com.nothing.camera", "com.transsion.camera",
        "com.vivo.camera", "com.mi.android.globalcamera",
    )

    val CLOCKS = setOf(
        "com.android.deskclock", "com.google.android.deskclock", "com.sec.android.app.clockpackage",
        "com.oneplus.deskclock", "com.coloros.alarmclock", "com.android.alarmclock",
    )

    val ALL: Set<String> = SYSTEM + SETTINGS + PHONE + MESSAGES + CAMERAS + CLOCKS

    val HELPERS = setOf(
        "com.android.documentsui", "com.google.android.documentsui", "com.android.intentresolver",
        "com.android.providers.media.module", "com.google.android.providers.media.module",
        "com.android.credentialmanager", "com.android.printspooler", "com.android.captiveportallogin",
        "com.google.android.captiveportallogin", "com.android.certinstaller", "com.android.keychain",
        "com.android.bluetooth", "com.android.vending",
    )

    fun build(self: String, dynamic: Collection<String>): Set<String> = ALL + self + dynamic
}
