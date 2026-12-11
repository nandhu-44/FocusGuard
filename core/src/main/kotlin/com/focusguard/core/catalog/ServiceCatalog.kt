package com.focusguard.core.catalog

import com.focusguard.core.net.Hosts

enum class ServiceCategory(val label: String) {
    SOCIAL("Social"),
    SHORT_VIDEO("Short video"),
    VIDEO("Video and streaming"),
    MESSAGING("Messaging"),
    FORUMS("Forums and feeds"),
    GAMES("Games"),
    SHOPPING("Shopping"),
    DATING("Dating"),
}

data class Service(
    val id: String,
    val name: String,
    val category: ServiceCategory,
    val packages: Set<String>,
    val domains: Set<String> = emptySet(),
    val exactHosts: Set<String> = emptySet(),
    val popular: Boolean = false,
) {
    val appOnly: Boolean get() = domains.isEmpty() && exactHosts.isEmpty()
}

data class DomainRules(
    val blockSuffixes: Set<String>,
    val blockExact: Set<String>,
    val allowSuffixes: Set<String>,
) {
    val isEmpty: Boolean get() = blockSuffixes.isEmpty() && blockExact.isEmpty()

    fun blocks(name: String): Boolean {
        val host = Hosts.canonical(name)
        if (host.isEmpty()) return false
        if (host in blockExact) return true
        var candidate = host
        while (true) {
            if (candidate in allowSuffixes) return false
            if (candidate in blockSuffixes) return true
            val dot = candidate.indexOf('.')
            if (dot < 0) return false
            candidate = candidate.substring(dot + 1)
        }
    }

    companion object {
        val EMPTY = DomainRules(emptySet(), emptySet(), emptySet())
    }
}

object ServiceCatalog {
    private fun s(
        id: String,
        name: String,
        category: ServiceCategory,
        packages: Set<String>,
        domains: Set<String> = emptySet(),
        exactHosts: Set<String> = emptySet(),
        popular: Boolean = false,
    ) = Service(id, name, category, packages, domains, exactHosts, popular)

    val services: List<Service> = listOf(
        s("instagram", "Instagram", ServiceCategory.SOCIAL, setOf("com.instagram.android", "com.instagram.lite"),
            setOf("instagram.com", "cdninstagram.com", "igcdn.com", "ig.me", "instagr.am"), popular = true),
        s("facebook", "Facebook", ServiceCategory.SOCIAL, setOf("com.facebook.katana", "com.facebook.lite"),
            setOf("facebook.com", "fb.com", "fb.me", "fb.watch"), popular = true),
        s("threads", "Threads", ServiceCategory.SOCIAL, setOf("com.instagram.barcelona"), setOf("threads.net", "threads.com")),
        s("x", "X (Twitter)", ServiceCategory.SOCIAL, setOf("com.twitter.android", "com.twitter.android.lite"),
            setOf("x.com", "twitter.com", "twimg.com", "t.co"), popular = true),
        s("snapchat", "Snapchat", ServiceCategory.SOCIAL, setOf("com.snapchat.android"),
            setOf("snapchat.com", "snap.com", "sc-cdn.net", "sc-static.net", "sc-gw.com", "sc-prod.net", "snapkit.com", "snap-dev.net"),
            setOf("feelinsonice.appspot.com", "feelinsonice-hrd.appspot.com"), popular = true),
        s("pinterest", "Pinterest", ServiceCategory.SOCIAL, setOf("com.pinterest"), setOf("pinterest.com", "pinimg.com", "pin.it")),
        s("linkedin", "LinkedIn", ServiceCategory.SOCIAL, setOf("com.linkedin.android"), setOf("linkedin.com", "licdn.com", "lnkd.in")),
        s("sharechat", "ShareChat", ServiceCategory.SOCIAL, setOf("in.mohalla.sharechat"), setOf("sharechat.com")),
        s("tiktok", "TikTok", ServiceCategory.SHORT_VIDEO,
            setOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.zhiliaoapp.musically.go"),
            setOf(
                "tiktok.com", "tiktokv.com", "tiktokv.us", "tiktokv.eu", "tiktokw.us", "tiktokcdn.com", "tiktokcdn-us.com",
                "tiktokcdn-eu.com", "ttwstatic.com", "byteoversea.com", "ibytedtos.com", "musical.ly",
            ),
            popular = true),
        s("moj", "Moj and MX TakaTak", ServiceCategory.SHORT_VIDEO,
            setOf("in.mohalla.video", "com.mxtakatak.android", "com.next.innovation.takatak"), setOf("mojapp.in"), popular = true),
        s("josh", "Josh", ServiceCategory.SHORT_VIDEO, setOf("com.eterno.shortvideos"), setOf("myjosh.in"), popular = true),
        s("youtube", "YouTube", ServiceCategory.VIDEO,
            setOf(
                "com.google.android.youtube", "app.revanced.android.youtube", "com.vanced.android.youtube",
                "org.schabi.newpipe", "com.github.libretube",
            ),
            setOf("youtube.com", "youtu.be", "yt.be", "youtube-nocookie.com"),
            setOf("youtube.googleapis.com", "yt3.ggpht.com", "yt3.googleusercontent.com"), popular = true),
        s("youtube_music", "YouTube Music", ServiceCategory.VIDEO,
            setOf("com.google.android.apps.youtube.music", "app.revanced.android.apps.youtube.music"), setOf("music.youtube.com")),
        s("youtube_kids", "YouTube Kids", ServiceCategory.VIDEO, setOf("com.google.android.apps.youtube.kids"), setOf("youtubekids.com")),
        s("netflix", "Netflix", ServiceCategory.VIDEO, setOf("com.netflix.mediaclient"),
            setOf("netflix.com", "nflxvideo.net", "nflximg.net", "nflxext.com", "nflxso.net"), popular = true),
        s("prime_video", "Prime Video", ServiceCategory.VIDEO, setOf("com.amazon.avod.thirdpartyclient"),
            setOf("primevideo.com", "aiv-cdn.net", "aiv-delivery.net", "amazonvideo.com")),
        s("hotstar", "JioHotstar", ServiceCategory.VIDEO, setOf("in.startv.hotstar", "in.startv.hotstar.dplus"),
            setOf("hotstar.com", "jiohotstar.com", "hotstarext.com")),
        s("jiocinema", "JioCinema", ServiceCategory.VIDEO, setOf("com.jio.media.ondemand"), setOf("jiocinema.com")),
        s("twitch", "Twitch", ServiceCategory.VIDEO, setOf("tv.twitch.android.app"), setOf("twitch.tv", "ttvnw.net", "jtvnw.net", "twitchcdn.net")),
        s("whatsapp", "WhatsApp", ServiceCategory.MESSAGING, setOf("com.whatsapp", "com.whatsapp.w4b"), setOf("whatsapp.com", "whatsapp.net", "wa.me")),
        s("messenger", "Messenger", ServiceCategory.MESSAGING, setOf("com.facebook.orca", "com.facebook.mlite"), setOf("messenger.com", "m.me")),
        s("telegram", "Telegram", ServiceCategory.MESSAGING,
            setOf("org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram", "org.telegram.plus"),
            setOf("telegram.org", "t.me", "telegram.me", "telesco.pe", "tdesktop.com")),
        s("discord", "Discord", ServiceCategory.MESSAGING, setOf("com.discord"),
            setOf("discord.com", "discord.gg", "discordapp.com", "discordapp.net", "discord.media")),
        s("reddit", "Reddit", ServiceCategory.FORUMS, setOf("com.reddit.frontpage"),
            setOf("reddit.com", "redd.it", "redditmedia.com", "redditstatic.com", "reddituploads.com"), popular = true),
        s("quora", "Quora", ServiceCategory.FORUMS, setOf("com.quora.android"), setOf("quora.com", "quoracdn.net")),
        s("ninegag", "9GAG", ServiceCategory.FORUMS, setOf("com.ninegag.android.app"), setOf("9gag.com", "9cache.com")),
        s("tumblr", "Tumblr", ServiceCategory.FORUMS, setOf("com.tumblr"), setOf("tumblr.com")),
        s("bgmi", "BGMI", ServiceCategory.GAMES, setOf("com.pubg.imobile"), popular = true),
        s("pubg", "PUBG Mobile", ServiceCategory.GAMES, setOf("com.tencent.ig")),
        s("freefire", "Free Fire", ServiceCategory.GAMES, setOf("com.dts.freefireth", "com.dts.freefiremax"), popular = true),
        s("cod_mobile", "Call of Duty Mobile", ServiceCategory.GAMES, setOf("com.activision.callofduty.shooter")),
        s("clash_of_clans", "Clash of Clans", ServiceCategory.GAMES, setOf("com.supercell.clashofclans")),
        s("clash_royale", "Clash Royale", ServiceCategory.GAMES, setOf("com.supercell.clashroyale")),
        s("brawl_stars", "Brawl Stars", ServiceCategory.GAMES, setOf("com.supercell.brawlstars")),
        s("roblox", "Roblox", ServiceCategory.GAMES, setOf("com.roblox.client"), setOf("roblox.com", "rbxcdn.com")),
        s("minecraft", "Minecraft", ServiceCategory.GAMES, setOf("com.mojang.minecraftpe")),
        s("genshin", "Genshin Impact", ServiceCategory.GAMES, setOf("com.miHoYo.GenshinImpact")),
        s("candy_crush", "Candy Crush", ServiceCategory.GAMES, setOf("com.king.candycrushsaga")),
        s("subway_surfers", "Subway Surfers", ServiceCategory.GAMES, setOf("com.kiloo.subwaysurf")),
        s("ludo_king", "Ludo King", ServiceCategory.GAMES, setOf("com.ludo.king")),
        s("eight_ball_pool", "8 Ball Pool", ServiceCategory.GAMES, setOf("com.miniclip.eightballpool")),
        s("amazon", "Amazon Shopping", ServiceCategory.SHOPPING,
            setOf("in.amazon.mShop.android.shopping", "com.amazon.mShop.android.shopping"),
            setOf("amzn.in", "amzn.to", "amzn.eu", "a.co"), amazonStorefronts()),
        s("flipkart", "Flipkart", ServiceCategory.SHOPPING, setOf("com.flipkart.android"), setOf("flipkart.com", "flixcart.com")),
        s("myntra", "Myntra", ServiceCategory.SHOPPING, setOf("com.myntra.android"), setOf("myntra.com", "myntassets.com")),
        s("meesho", "Meesho", ServiceCategory.SHOPPING, setOf("com.meesho.supply"), setOf("meesho.com")),
        s("aliexpress", "AliExpress", ServiceCategory.SHOPPING, setOf("com.alibaba.aliexpresshd"), setOf("aliexpress.com")),
        s("shein", "SHEIN", ServiceCategory.SHOPPING, setOf("com.zzkko"), setOf("shein.com")),
        s("tinder", "Tinder", ServiceCategory.DATING, setOf("com.tinder"), setOf("tinder.com", "gotinder.com")),
        s("bumble", "Bumble", ServiceCategory.DATING, setOf("com.bumble.app"), setOf("bumble.com")),
        s("hinge", "Hinge", ServiceCategory.DATING, setOf("co.hinge.app"), setOf("hinge.co")),
    )

    private fun amazonStorefronts(): Set<String> =
        listOf("com", "in", "co.uk", "de", "fr", "it", "es", "nl", "ca", "com.au", "co.jp", "com.br", "com.mx", "ae", "sa", "sg")
            .flatMapTo(LinkedHashSet()) { tld -> listOf("amazon.$tld", "www.amazon.$tld", "m.amazon.$tld") }

    val sharedSuffixes: Map<String, Set<String>> = mapOf(
        "fbcdn.net" to setOf("facebook", "instagram", "messenger", "threads"),
        "facebook.net" to setOf("facebook", "messenger"),
        "googlevideo.com" to setOf("youtube", "youtube_music", "youtube_kids"),
        "ytimg.com" to setOf("youtube", "youtube_music", "youtube_kids"),
    )

    val sharedExact: Map<String, Set<String>> = mapOf(
        "youtubei.googleapis.com" to setOf("youtube", "youtube_music", "youtube_kids"),
    )

    private val byId: Map<String, Service> = services.associateBy { it.id }
    private val byPackage: Map<String, Service> = services.flatMap { svc -> svc.packages.map { it to svc } }.toMap()

    fun byId(id: String): Service? = byId[id]

    fun forPackage(pkg: String): Service? = byPackage[pkg]

    fun popular(): List<Service> = services.filter { it.popular }

    fun byCategory(): Map<ServiceCategory, List<Service>> = services.groupBy { it.category }

    fun packagesFor(ids: Collection<String>): Set<String> = ids.flatMapTo(HashSet()) { byId[it]?.packages.orEmpty() }

    fun domainRules(blocked: Set<String>, userDomains: Set<String> = emptySet()): DomainRules {
        val blockSuffixes = HashSet<String>()
        val blockExact = HashSet<String>()
        for (id in blocked) {
            val svc = byId[id] ?: continue
            blockSuffixes += svc.domains
            blockExact += svc.exactHosts
        }
        val explicit = userDomains.mapNotNullTo(HashSet()) { domain -> Hosts.canonical(domain).takeIf { it.isNotEmpty() } }
        blockSuffixes += explicit
        val allow = HashSet<String>()
        for (svc in services) {
            if (svc.id in blocked) continue
            for (domain in svc.domains) {
                val underBlocked = blockSuffixes.any { parent -> domain.endsWith(".$parent") }
                val underExplicit = explicit.any { parent -> domain == parent || domain.endsWith(".$parent") }
                if (underBlocked && !underExplicit) allow += domain
            }
        }
        return DomainRules(blockSuffixes, blockExact, allow)
    }

    fun sharedOwners(name: String): Set<String>? {
        val host = Hosts.canonical(name)
        if (host.isEmpty()) return null
        sharedExact[host]?.let { return it }
        var candidate = host
        while (true) {
            sharedSuffixes[candidate]?.let { return it }
            val dot = candidate.indexOf('.')
            if (dot < 0) return null
            candidate = candidate.substring(dot + 1)
        }
    }
}
