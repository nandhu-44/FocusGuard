package com.focusguard

/** Apps that are never blocked or hidden: the launcher, Phone, Camera, keyboard and system UI. */
object Essentials {
    val SYSTEM = setOf(
        "android", "com.android.systemui", "com.android.phone", "com.android.incallui",
        "com.android.server.telecom", "com.google.android.dialer", "com.android.dialer",
        "com.samsung.android.dialer", "com.android.emergency", "com.android.contacts",
        "com.google.android.contacts", "com.samsung.android.app.contacts",
    )

    val CAMERAS = setOf(
        "com.android.camera", "com.android.camera2", "com.google.android.GoogleCamera",
        "com.sec.android.app.camera", "com.samsung.android.camera", "com.motorola.camera3",
        "com.huawei.camera", "com.oppo.camera", "com.oneplus.camera", "com.asus.camera",
        "com.sonyericsson.android.camera", "com.nothing.camera", "com.transsion.camera",
        "com.vivo.camera", "com.mi.android.globalcamera",
    )

    fun build(
        self: String,
        homes: Collection<String>,
        dialer: String?,
        defaultCamera: String?,
        imes: Collection<String>,
        installersNeeded: Boolean,
    ): Set<String> {
        val s = HashSet<String>()
        s += self; s += SYSTEM; s += CAMERAS; s += homes; s += imes
        dialer?.let { s += it }
        defaultCamera?.let { s += it }
        if (installersNeeded) s += ScreenRules.INSTALLERS
        return s
    }
}
