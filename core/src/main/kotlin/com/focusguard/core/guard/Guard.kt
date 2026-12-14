package com.focusguard.core.guard

import kotlinx.serialization.Serializable

@Serializable
data class SnapNode(
    val text: String? = null,
    val desc: String? = null,
    val id: String? = null,
    val cls: String? = null,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val focused: Boolean = false,
    val depth: Int = 0,
)

@Serializable
data class ScreenSnapshot(
    val pkg: String,
    val cls: String? = null,
    val nodes: List<SnapNode> = emptyList(),
    val truncated: Boolean = false,
)

@Serializable
enum class GuardSurface { UNINSTALL, APP_INFO, ACCESSIBILITY, DEVICE_ADMIN }

data class GuardIdentity(val label: String, val description: String, val adminDescription: String = "", val protectionDescription: String = "")

object GuardTargets {
    val SETTINGS = setOf("com.android.settings", "com.samsung.accessibility", "com.miui.securitycenter", "com.coloros.safecenter")
    val INSTALLERS = setOf(
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.samsung.android.packageinstaller",
        "com.miui.packageinstaller",
        "com.oplus.packageinstaller",
        "com.coloros.packageinstaller",
        "com.vivo.appinstaller",
    )
    val LAUNCHERS = setOf(
        "com.sec.android.app.launcher",
        "com.miui.home",
        "com.mi.android.globallauncher",
        "com.android.launcher",
        "com.android.launcher3",
        "com.oplus.launcher",
        "com.oppo.launcher",
        "com.oneplus.launcher",
        "com.bbk.launcher2",
        "com.google.android.apps.nexuslauncher",
    )
    val NEVER = setOf(
        "com.google.android.settings.intelligence",
        "com.android.settings.intelligence",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller",
        "com.android.vpndialogs",
        "com.android.systemui",
    )

    fun watches(pkg: String): Boolean = GuardScope.DEFAULT.watches(pkg)
}

data class GuardScope(
    val settings: Set<String> = GuardTargets.SETTINGS,
    val installers: Set<String> = GuardTargets.INSTALLERS,
    val launchers: Set<String> = GuardTargets.LAUNCHERS,
) {
    fun watches(pkg: String): Boolean = pkg !in GuardTargets.NEVER && (pkg in settings || pkg in installers)

    fun watches(pkg: String, cls: String?): Boolean = watches(pkg) || (isLauncher(pkg) && cls != null && isDialogClass(cls))

    fun isInstaller(pkg: String): Boolean = pkg !in GuardTargets.NEVER && pkg in installers

    fun isLauncher(pkg: String): Boolean = pkg !in GuardTargets.NEVER && pkg in launchers

    fun with(
        settings: Collection<String> = emptyList(),
        installers: Collection<String> = emptyList(),
        launchers: Collection<String> = emptyList(),
    ): GuardScope {
        val extraSettings = settings.filter(::usable)
        val allSettings = this.settings + extraSettings
        val allInstallers = this.installers + installers.filter { usable(it) && it !in allSettings }
        val allLaunchers = this.launchers + launchers.filter { usable(it) && it !in allSettings && it !in allInstallers }
        return GuardScope(allSettings, allInstallers, allLaunchers)
    }

    private fun usable(pkg: String): Boolean = pkg.isNotBlank() && pkg != SYSTEM_RESOLVER && pkg !in GuardTargets.NEVER

    companion object {
        private const val SYSTEM_RESOLVER = "android"
        val DEFAULT = GuardScope()

        fun isDialogClass(cls: String): Boolean {
            val simple = cls.substringAfterLast('.').lowercase()
            return "dialog" in simple || "uninstall" in simple || "delete" in simple
        }
    }
}

object GuardClassifier {
    private const val MIN_DESCRIPTION = 24
    private const val MIN_BUTTONS = 2
    private val HEADER_TITLES = setOf(":id/entity_header_title", ":id/sec_app_info_title", ":id/app_name", ":id/am_app_name")
    private val DIALOG_BUTTON_IDS = setOf(":id/button1", ":id/button2", ":id/button3")
    private val WHITESPACE = Regex("\\s+")

    fun classify(snapshot: ScreenSnapshot, identity: GuardIdentity, uninstallFlow: Boolean, scope: GuardScope = GuardScope.DEFAULT): GuardSurface? {
        if (!scope.watches(snapshot.pkg, snapshot.cls)) return null
        val nodes = snapshot.nodes
        if (nodes.any { it.editable }) return null
        val label = normalize(identity.label)
        if (label.isEmpty()) return null
        val namedRow = nodes.any { it.clickable && it.says(label) }
        val namedStatic = nodes.any { it.isStatic() && it.says(label) }
        if (scope.isInstaller(snapshot.pkg)) {
            val word = wordPattern(label)
            return if (uninstallFlow && nodes.any { it.isStatic() && word.containsMatchIn(normalize(it.text)) }) GuardSurface.UNINSTALL else null
        }
        if (scope.isLauncher(snapshot.pkg)) {
            if (namedRow) return null
            val word = wordPattern(label)
            val matches = nodes.any { it.isStatic() && word.containsMatchIn(normalize(it.text)) }
            return if (matches && nodes.count { it.isButton() } >= MIN_BUTTONS) GuardSurface.UNINSTALL else null
        }
        if (namedRow) return null
        val descriptions = listOf(identity.description, identity.protectionDescription).map(::normalize).filter { it.length >= MIN_DESCRIPTION }
        if (nodes.any { node -> node.isStatic() && descriptions.any { normalize(node.text).contains(it) } }) return GuardSurface.ACCESSIBILITY
        val adminDescription = normalize(identity.adminDescription)
        if (adminDescription.length >= MIN_DESCRIPTION && nodes.any { it.isStatic() && normalize(it.text).contains(adminDescription) }) return GuardSurface.DEVICE_ADMIN
        if (nodes.any { node -> node.id != null && HEADER_TITLES.any { node.id.endsWith(it) } && node.says(label) }) return GuardSurface.APP_INFO
        if (namedStatic && nodes.count { it.isButton() } >= MIN_BUTTONS) return GuardSurface.APP_INFO
        return null
    }

    fun normalize(text: String?): String = text.orEmpty().replace('\u00A0', ' ').trim().replace(WHITESPACE, " ")

    private fun wordPattern(label: String): Regex = Regex("(?<![\\p{L}\\p{N}_])" + Regex.escape(label) + "(?![\\p{L}\\p{N}_])")

    private fun SnapNode.isStatic(): Boolean = !editable && !clickable

    private fun SnapNode.says(value: String): Boolean = normalize(text) == value

    private fun SnapNode.isButton(): Boolean = clickable && !text.isNullOrBlank() && (
        cls == "android.widget.Button" ||
            cls?.endsWith(".MaterialButton") == true ||
            cls?.endsWith(".AppCompatButton") == true ||
            (id != null && DIALOG_BUTTON_IDS.any { id.endsWith(it) })
        )
}

class GuardSession(private val scope: GuardScope = GuardScope.DEFAULT) {
    private var uninstallPackage: String? = null
    private var uninstallAt = Long.MIN_VALUE

    fun onWindow(pkg: String, cls: String?, now: Long) {
        if (!scope.isInstaller(pkg) || cls == null) return
        val name = cls.substringAfterLast('.').lowercase()
        val opens = "uninstall" in name || ("delete" in name && "install" !in name && "staged" !in name)
        val clears = "install" in name && "uninstall" !in name
        when {
            opens -> {
                uninstallPackage = pkg
                uninstallAt = now
            }
            clears && uninstallPackage == pkg -> uninstallPackage = null
        }
    }

    fun uninstallFlow(pkg: String, now: Long): Boolean = uninstallPackage == pkg && now - uninstallAt in 0..UNINSTALL_WINDOW_MS

    companion object {
        const val UNINSTALL_WINDOW_MS = 15_000L
    }
}
