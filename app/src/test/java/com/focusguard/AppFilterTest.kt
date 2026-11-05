package com.focusguard

import kotlin.test.Test
import kotlin.test.assertEquals

class AppFilterTest {
    private val apps = listOf(AppRow("com.instagram.android", "Instagram"), AppRow("com.google.android.youtube", "YouTube"),
        AppRow("com.android.chrome", "Chrome"), AppRow("org.fdroid", "F-Droid"))

    @Test fun emptyQueryReturnsAllInOrder() { assertEquals(apps, filterApps(apps, "")); assertEquals(apps, filterApps(apps, "   ")) }
    @Test fun matchesNameIgnoringCase() = assertEquals(listOf("Instagram"), filterApps(apps, "INSTA").map { it.label })
    @Test fun matchesPackageId() =
        assertEquals(listOf("Instagram", "YouTube", "Chrome"), filterApps(apps, "android").map { it.label })
    @Test fun noMatchGivesEmpty() = assertEquals(0, filterApps(apps, "zzz").size)
    @Test fun trimsQuery() = assertEquals(listOf("YouTube"), filterApps(apps, "  tube ").map { it.label })
}
