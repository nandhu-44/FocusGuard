package com.focusguard.app

import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ArchitectureTest {
    private val manifest = File("src/main/AndroidManifest.xml").readText()
    private val accessibility = File("src/main/res/xml/accessibility_service.xml").readText()
    private val protection = File("src/main/res/xml/protection_service.xml").readText()
    private val sources = File("src/main/kotlin").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    private fun attribute(xml: String, name: String): String? = Regex("$name=\"([^\"]*)\"").find(xml)?.groupValues?.get(1)

    @Test fun deviceAdminHasZeroInvasivePoliciesAndNoDeviceOwner() {
        val adminXml = File("src/main/res/xml/device_admin.xml").readText()
        assertTrue(adminXml.contains("<uses-policies />") || adminXml.contains("<uses-policies/>"))
        listOf("wipe-data", "force-lock", "limit-password", "reset-password", "disable-camera", "encrypted-storage", "watch-login", "expire-password", "disable-keyguard-features")
            .forEach { assertFalse(adminXml.contains(it), "device_admin.xml must not request $it") }
        val forbidden = listOf("addUserRestriction", "DISALLOW_SAFE_BOOT", "DISALLOW_FACTORY_RESET", "DISALLOW_APPS_CONTROL", "wipeData", "lockNow", "resetPassword", "setPasswordQuality", "setCameraDisabled", "isDeviceOwnerApp")
        assertTrue(sources.none { src -> forbidden.any { src.readText().contains(it) } })
        assertTrue(sources.single { it.name == "LockController.kt" }.readText().contains("releaseAdmin()"))
    }

    @Test fun nothingDrawsOverOtherAppsOrTheLockScreen() {
        listOf("showWhenLocked", "turnScreenOn", "USE_FULL_SCREEN_INTENT")
            .forEach { assertFalse(manifest.contains(it), "manifest must not contain $it") }
        val drawing = Regex("addView\\(|TYPE_APPLICATION_OVERLAY|TYPE_SYSTEM_ALERT|TYPE_SYSTEM_OVERLAY|\\bTYPE_PHONE\\b|WindowManager\\.LayoutParams\\(|setShowWhenLocked|setTurnScreenOn")
        val offenders = sources.filter { drawing.containsMatchIn(it.readText()) }
        assertTrue(offenders.isEmpty(), "nothing may draw over other apps: ${offenders.map { it.name }}")
        assertEquals(listOf("Health.kt"), sources.filter { it.readText().contains("canDrawOverlays") }.map { it.name })
    }

    @Test fun backupsAreDisabled() {
        assertEquals("false", attribute(manifest, "android:allowBackup"))
        assertEquals("@xml/data_extraction_rules", attribute(manifest, "android:dataExtractionRules"))
        assertEquals("@xml/backup_rules", attribute(manifest, "android:fullBackupContent"))
    }

    @Test fun exportedComponentsAreTheLauncherOrBoundOnlyBySystem() {
        val components = Regex("<(activity|service|receiver|provider)\\b([^>]*)>").findAll(manifest).map { it.groupValues[2] }.toList()
        components.filter { attribute(it, "android:exported") == "true" }.forEach { attrs ->
            val name = attribute(attrs, "android:name")
            val permission = attribute(attrs, "android:permission")
            assertTrue(
                name == ".MainActivity" || permission in setOf(
                    "android.permission.BIND_ACCESSIBILITY_SERVICE",
                    "android.permission.BIND_VPN_SERVICE",
                    "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE",
                    "android.permission.BIND_DEVICE_ADMIN",
                    "android.permission.BIND_QUICK_SETTINGS_TILE",
                ),
                "$name is exported without a system-only permission",
            )
        }
    }

    @Test fun accessibilityListensToWindowStateChangesOnly() {
        listOf(accessibility, protection).forEach { xml ->
            assertEquals("typeWindowStateChanged", attribute(xml, "android:accessibilityEventTypes"))
            assertEquals(null, attribute(xml, "android:accessibilityFlags"))
            listOf("typeWindowContentChanged", "typeViewScrolled", "typeAllMask", "flagRetrieveInteractiveWindows", "flagReportViewIds", "canPerformGestures", "canRequestFilterKeyEvents", "canTakeScreenshot")
                .forEach { assertFalse(xml.contains(it), "accessibility config must not contain $it") }
        }
    }

    @Test fun theBlockerNeverReadsTheScreenOnlyLockProtectionDoes() {
        assertEquals(null, attribute(accessibility, "android:canRetrieveWindowContent"))
        assertEquals("true", attribute(protection, "android:canRetrieveWindowContent"))
        val service = sources.single { it.name == "ProtectionService.kt" }.readText()
        assertTrue(service.contains("disableSelf()"), "lock protection turns itself off when no protected lock runs")
    }

    @Test fun windowContentIsOnlyReadInsideGuard() {
        val forbidden = Regex("rootInActiveWindow|getRootInActiveWindow|\\.getSource\\(|\\bsource\\b\\s*[?.]|getWindows\\(|\\bwindows\\b\\s*[?.]|findAccessibilityNodeInfos|AccessibilityNodeInfo")
        val offenders = sources.filter { "/guard/" !in it.path.replace('\\', '/') && forbidden.containsMatchIn(it.readText()) }
        assertTrue(offenders.isEmpty(), "node access outside guard/: ${offenders.map { it.name }}")
    }

    @Test fun viewIdsAndWindowReadsAreSwitchedOnOnlyInsideGuard() {
        val offenders = sources.filter { "/guard/" !in it.path.replace('\\', '/') && it.readText().contains("FLAG_REPORT_VIEW_IDS") }
        assertTrue(offenders.isEmpty(), "view ids requested outside guard/: ${offenders.map { it.name }}")
        val guard = sources.filter { "/guard/" in it.path.replace('\\', '/') }.joinToString("\n") { it.readText() }
        assertTrue(guard.contains("scope.watches(pkg, cls)") && guard.contains("if (!armed()) return"))
    }

    @Test fun releaseBuildsAreShrunkAndNeverDebuggable() {
        val gradle = File("build.gradle.kts").readText()
        val release = gradle.substringAfter("buildTypes {").substringAfter("release {").substringBefore("}")
        assertTrue(release.contains("isMinifyEnabled = true") && release.contains("isShrinkResources = true"))
        assertTrue(release.contains("proguard-rules.pro"))
        assertTrue(release.contains("signingConfig = signingConfigs.findByName(\"release\")"))
        assertFalse(release.contains("debug"), "release builds never use the debug key")
        assertTrue(listOf("RELEASE_KEYSTORE_PATH", "RELEASE_KEYSTORE_PASSWORD", "RELEASE_KEY_ALIAS", "RELEASE_KEY_PASSWORD").all(gradle::contains))
        assertFalse(gradle.contains("isDebuggable = true"))
        val rules = File("proguard-rules.pro").readText()
        listOf("\$\$serializer", "Companion", "INSTANCE", "kotlinx.serialization.KSerializer serializer(...)").forEach {
            assertTrue(rules.contains(it), "keep rules must cover $it")
        }
    }

    @Test fun onlyTheUsageWatcherPollsAndOnlyWhileTheScreenIsOnAndUnlocked() {
        val polling = Regex("while\\s*\\(\\s*true\\s*\\)|scheduleAtFixedRate|scheduleWithFixedDelay|postDelayed|Timer\\(\\)|repeatOnLifecycle|Thread\\.sleep|WakeLock")
        val watched = listOf("/enforce/", "/vpn/", "/notify/", "/watch/")
        val offenders = sources.filter { file ->
            watched.any { it in file.path.replace('\\', '/') } && file.name != "UsageWatcher.kt" && polling.containsMatchIn(file.readText())
        }
        assertTrue(offenders.isEmpty(), "polling in enforcement, the VPN or the watcher: ${offenders.map { it.name }}")
        assertTrue(sources.none { it.readText().contains("WakeLock") }, "nothing holds the phone awake")
        val watcher = sources.single { it.name == "UsageWatcher.kt" }.readText()
        val interval = Regex("INTERVAL_MS = ([0-9_]+)L").find(watcher)!!.groupValues[1].replace("_", "").toLong()
        assertTrue(interval >= 500, "the watcher checks at most twice a second")
        assertFalse(Regex("while\\s*\\(\\s*true|Thread\\.sleep|scheduleAtFixedRate|Timer\\(\\)").containsMatchIn(watcher))
        val service = sources.single { it.name == "AppWatchService.kt" }.readText()
        assertTrue(service.contains("onScreenOff = ::screenOff") && Regex("fun screenOff\\(\\)[^}]*watcher\\.pause\\(\\)").containsMatchIn(service), "polling stops when the screen turns off")
        assertTrue(watcher.contains("if (!interactive())"), "the watcher stops itself if it ever runs with the screen off")
        assertTrue(service.contains("isInteractive") && service.contains("isKeyguardLocked"), "polling starts only while the screen is on and unlocked")
    }

    @Test fun usageEventsAreReadOnlyByTheWatcher() {
        val readers = sources.filter { it.readText().contains("UsageStatsManager") || it.readText().contains("queryEvents") }.map { it.name }
        assertEquals(listOf("UsageWatcher.kt"), readers)
    }

    @Test fun theUsageEngineNeverTouchesAccessibility() {
        val watch = sources.filter { "/watch/" in it.path.replace('\\', '/') }
        assertTrue(watch.isNotEmpty())
        watch.forEach { file ->
            assertFalse(file.readText().contains("android.accessibilityservice") || file.readText().contains("android.view.accessibility"), "${file.name} must not use accessibility")
        }
    }

    @Test fun hiddenNotificationsAlwaysComeBack() {
        val notify = sources.filter { "/notify/" in it.path.replace('\\', '/') }.joinToString("\n") { it.readText() }
        assertTrue(notify.contains("snoozeNotification("))
        listOf("cancelNotification", "cancelAllNotifications", "setNotificationsShown", "migrateNotificationFilter").forEach {
            assertFalse(notify.contains(it), "notification hiding must only snooze: $it")
        }
        val listener = Regex("<service[^>]*NotificationHider[\\s\\S]*?</service>").find(manifest)?.value.orEmpty()
        assertEquals("conversations|alerting|silent", attribute(listener.substringAfter("default_filter_types"), "android:value"))
    }

    @Test fun theVpnCarriesDnsOnly() {
        val service = sources.single { it.name == "DnsVpnService.kt" }.readText()
        listOf("addRoute(\"0.0.0.0\"", "addRoute(\"::\"", "addRoute(\"0::\"", "setHttpProxy", "excludeRoute").forEach {
            assertFalse(service.contains(it), "the VPN must not route everything: $it")
        }
        assertTrue(service.contains("addRoute(Tunnel.DNS4, 32)") && service.contains("addRoute(Tunnel.DNS6, 128)"))
        assertTrue(service.contains("addDisallowedApplication(packageName)"))
        assertTrue(sources.none { it.readText().contains("HttpURLConnection") })
        val core = File("../core/src/main/kotlin").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        val all = sources + core
        fun only(pattern: String, allowed: List<String>, why: String) {
            val regex = Regex(pattern)
            assertEquals(allowed, all.filter { regex.containsMatchIn(it.readText()) }.map { it.name }.sorted(), why)
        }
        only("(?<![A-Za-z])Socket\\(|SSLSocketFactory|(?<![A-Za-z])SocketFactory|SocketChannel", listOf("DotClient.kt"), "only encrypted DNS opens TCP connections")
        only("(?<![A-Za-z])DatagramSocket\\(|DatagramChannel", listOf("TunLoop.kt"), "only the DNS forwarder opens UDP sockets")
        only("openConnection\\(|openStream\\(|ServerSocket|(?<!Https)URLConnection|OkHttp|HttpClient", emptyList(), "no other network access at all")
        only("getByName\\(|getAllByName\\(", listOf("DotClient.kt"), "the only name lookup is encrypted DNS finding its server")
    }

    @Test fun noDnsProvidersAreBuiltIn() {
        val core = File("../core/src/main/kotlin").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        val resources = File("src/main/res").walkTopDown().filter { it.isFile && it.extension == "xml" }.toList()
        val bypassBlocklistsAndMigration = setOf("Tunnel.kt", "DnsSafety.kt", "ConfigMigrations.kt")
        val providers = Regex(
            "(?i)\\b(cloudflare|cleanbrowsing|adguard|quad9|opendns|nextdns|controld|mullvad|pi-?hole)|\\b1\\.[01]\\.[01]\\.[0-9]\\b|\\b8\\.8\\.[48]\\.[48]\\b|\\b9\\.9\\.9\\.9\\b|185\\.228\\.16[89]|94\\.140\\.1[45]",
        )
        assertTrue(core.isNotEmpty())
        val offenders = (sources + core + resources).filter { it.name !in bypassBlocklistsAndMigration && providers.containsMatchIn(it.readText()) }
        assertTrue(offenders.isEmpty(), "built-in DNS providers in: ${offenders.map { it.name }}")
    }

    @Test fun focusGuardsOwnLookupsAlwaysBypassItsTunnelEvenInStrictMode() {
        val loop = sources.single { it.name == "TunLoop.kt" }.readText()
        val sockets = Regex("(?<![A-Za-z])DatagramSocket\\(").findAll(loop).count()
        assertTrue(sockets > 0)
        assertEquals(sockets, Regex("protect\\(socket\\)").findAll(loop).count(), "every upstream socket is protected from the tunnel")
        val dot = sources.single { it.name == "DotClient.kt" }.readText()
        val tcpSockets = Regex("(?<![A-Za-z.])Socket\\(\\)").findAll(dot).count()
        assertTrue(tcpSockets > 0)
        assertEquals(tcpSockets, Regex("protect\\(socket\\)").findAll(dot).count(), "every encrypted DNS connection is protected from the tunnel")
        assertTrue(dot.contains("getDefaultHostnameVerifier().verify(host"), "encrypted DNS checks the server's certificate name")
        assertTrue(dot.contains("endpointIdentificationAlgorithm = \"HTTPS\""), "the TLS stack checks the certificate name too")
        assertTrue(dot.contains("SNIHostName(host)"), "the server name is sent in the handshake")
        assertTrue(dot.contains("bindSocket(socket)"), "encrypted DNS connections use the real network, never the tunnel")
        assertTrue(sources.single { it.name == "DnsVpnService.kt" }.readText().contains("addDisallowedApplication(packageName)"))
    }

    @Test fun codeHasNoComments() {
        val comment = Regex("^\\s*//|(^|\\s)/\\*|^\\s*\\*\\s", RegexOption.MULTILINE)
        val withComments = (sources + File("src/test/kotlin").walkTopDown().filter { it.isFile && it.extension == "kt" })
            .filter { file -> file.readLines().any { line -> comment.containsMatchIn(line) && !line.contains("://") } }
        assertTrue(withComments.isEmpty(), "comments found in ${withComments.map { it.name }}")
    }
}
