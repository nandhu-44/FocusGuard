package com.focusguard.app.vpn

enum class WebState { NO_RULES, OFF, FAILED, PRIVATE_DNS, NEEDS_PERMISSION, WAITING, STARTING, ON }

data class WebStatus(
    val state: WebState = WebState.NO_RULES,
    val until: Long? = null,
    val nextStart: Long? = null,
    val privateDnsHost: String? = null,
    val strict: Boolean = false,
    val activeLists: List<String> = emptyList(),
    val alwaysOn: Boolean = false,
    val locked: Boolean = false,
    val strictLocked: Boolean = false,
    val consented: Boolean = false,
    val customDns: Int = 0,
    val captive: Boolean = false,
    val encryptedDns: Boolean = false,
    val encryptedDnsFailing: Boolean = false,
) {
    val needsAction: Boolean get() = state in setOf(WebState.FAILED, WebState.PRIVATE_DNS, WebState.NEEDS_PERMISSION)

    val usesCustomDns: Boolean get() = customDns > 0 || encryptedDns
}

data class TunnelSpec(val strict: Boolean, val custom: List<String> = emptyList(), val dotHost: String? = null)

sealed interface Desired {
    data object Loading : Desired

    data object Stop : Desired

    data class Run(val spec: TunnelSpec) : Desired
}
