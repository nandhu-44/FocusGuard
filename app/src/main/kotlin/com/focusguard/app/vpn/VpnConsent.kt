package com.focusguard.app.vpn

import android.content.Context
import android.content.Intent
import android.net.VpnService

sealed interface VpnConsent {
    data object Granted : VpnConsent

    class Needed(val intent: Intent) : VpnConsent

    data object Unavailable : VpnConsent

    companion object {
        fun of(context: Context): VpnConsent = try {
            VpnService.prepare(context)?.let(::Needed) ?: Granted
        } catch (e: RuntimeException) {
            Unavailable
        }
    }
}
