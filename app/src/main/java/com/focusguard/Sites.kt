package com.focusguard

data class SiteGroup(val name: String, val blurb: String, val domains: List<String>)

/** Website blocking: turning what a browser's address bar shows into a host, and matching it to the blocklist. */
object Sites {
    val PRESETS: List<SiteGroup> = listOf(
        SiteGroup("Social media", "Endless feeds",
            listOf("facebook.com", "instagram.com", "tiktok.com", "x.com", "twitter.com", "snapchat.com", "threads.net", "pinterest.com", "tumblr.com")),
        SiteGroup("Video and streaming", "Easy to lose hours",
            listOf("youtube.com", "youtu.be", "netflix.com", "twitch.tv", "primevideo.com", "hotstar.com", "disneyplus.com", "dailymotion.com")),
        SiteGroup("Feeds and memes", "Scroll with no end",
            listOf("reddit.com", "9gag.com", "imgur.com", "quora.com", "buzzfeed.com", "ifunny.co")),
    )

    private val SCHEME = Regex("^[a-z][a-z0-9+.-]*://")
    private val PORT = Regex(":\\d+$")
    private val HOST = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$")

    /**
     * The host in [text] if it is a web address ("https://m.reddit.com/r/x?y", "reddit.com/hot"), else null.
     * Search words, placeholders ("Search or type web address") and IP addresses give null.
     */
    fun extractHost(text: String): String? {
        var s = text.trim().lowercase()
        if (s.isEmpty() || s.any { it.isWhitespace() }) return null
        s = s.replace(SCHEME, "")
        s = s.substringBefore('/').substringBefore('?').substringBefore('#')
        s = s.substringAfterLast('@')
        s = s.replace(PORT, "").trimEnd('.')
        if (!HOST.matches(s)) return null
        val tld = s.substringAfterLast('.')
        if (tld.length < 2 || tld.all { it.isDigit() }) return null
        return s
    }

    /** What to store when a user types a site: the host without a leading "www.". Null if it isn't a website. */
    fun normalize(input: String): String? = extractHost(input)?.removePrefix("www.")

    /** The blocklist entry that covers [host] (itself or any of its subdomains), or null. */
    fun blockedBy(host: String, blocked: Set<String>): String? =
        blocked.firstOrNull { host == it || host.endsWith(".$it") }

    /** The blocked site that the address bar text points at, or null if it is fine. */
    fun check(urlBarText: String, blocked: Set<String>): String? {
        if (blocked.isEmpty()) return null
        val host = extractHost(urlBarText) ?: return null
        return blockedBy(host, blocked)
    }
}

/** Known browsers and where they keep the address bar, so it can be read through Accessibility. */
object Browsers {
    val PACKAGES = setOf(
        "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary", "org.chromium.chrome",
        "com.google.android.apps.chrome", "com.brave.browser", "com.brave.browser_beta", "com.microsoft.emmx",
        "com.opera.browser", "com.opera.gx", "com.opera.mini.native", "com.vivaldi.browser",
        "org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix", "org.mozilla.focus", "org.mozilla.klar",
        "com.sec.android.app.sbrowser", "com.sec.android.app.sbrowser.beta", "com.duckduckgo.mobile.android",
        "com.kiwibrowser.browser", "com.mi.globalbrowser", "com.mi.globalbrowser.mini", "com.UCMobile.intl",
        "com.uc.browser.en", "com.huawei.browser", "com.yandex.browser", "org.torproject.torbrowser",
        "com.ecosia.android", "com.cloudmosa.puffinFree",
    )

    private val SUFFIXES = listOf(
        "url_bar", "location_bar_edit_text", "mozac_browser_toolbar_url_view", "url_bar_title",
        "url_field", "display_url", "omnibarTextInput", "url_edit_text", "search_box_text",
    )

    /** Candidate view ids for [pkg]'s address bar. */
    fun urlBarIds(pkg: String): List<String> = SUFFIXES.map { "$pkg:id/$it" }
}
