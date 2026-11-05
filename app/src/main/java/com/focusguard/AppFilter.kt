package com.focusguard

data class AppRow(val pkg: String, val label: String)

/** Case-insensitive search by app name or package id. An empty query returns everything. */
fun filterApps(apps: List<AppRow>, query: String): List<AppRow> {
    val q = query.trim()
    if (q.isEmpty()) return apps
    return apps.filter { it.label.contains(q, ignoreCase = true) || it.pkg.contains(q, ignoreCase = true) }
}
