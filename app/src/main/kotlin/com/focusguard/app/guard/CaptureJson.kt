package com.focusguard.app.guard

import com.focusguard.core.guard.ScreenSnapshot
import kotlinx.serialization.json.Json

object CaptureJson {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = false
        explicitNulls = false
    }

    fun encode(snapshot: ScreenSnapshot): String = json.encodeToString(ScreenSnapshot.serializer(), snapshot)
}
