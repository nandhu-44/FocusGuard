package com.focusguard.core.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

object ConfigMigrations {
    private val legacyFilters: Map<String, List<String>> = mapOf(
        "CLOUDFLARE_FAMILY" to listOf("1.1.1.3", "1.0.0.3", "2606:4700:4700::1113", "2606:4700:4700::1003"),
        "CLEANBROWSING_FAMILY" to listOf("185.228.168.168", "185.228.169.168", "2a0d:2a00:1::", "2a0d:2a00:2::"),
        "ADGUARD_FAMILY" to listOf("94.140.14.15", "94.140.15.16", "2a10:50c0::bad1:ff", "2a10:50c0::bad2:ff"),
    )

    fun migrate(json: JsonObject): JsonObject {
        val version = (json["schemaVersion"] as? JsonPrimitive)?.intOrNull ?: 1
        if (version >= Config.CURRENT_SCHEMA) return json
        val out = json.toMutableMap()
        val legacy = (out.remove("dnsProvider") as? JsonPrimitive)?.contentOrNull
        val servers = legacy?.let(legacyFilters::get)
        if (servers != null && out["customDns"] == null) {
            out["customDns"] = JsonObject(mapOf("servers" to JsonArray(servers.map(::JsonPrimitive))))
            out["dnsNotice"] = JsonPrimitive(true)
        }
        out["schemaVersion"] = JsonPrimitive(Config.CURRENT_SCHEMA)
        return JsonObject(out)
    }
}
