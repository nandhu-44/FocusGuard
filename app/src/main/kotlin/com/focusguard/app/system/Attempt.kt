package com.focusguard.app.system

inline fun attempt(block: () -> Unit) {
    try {
        block()
    } catch (e: RuntimeException) {
        return
    }
}
