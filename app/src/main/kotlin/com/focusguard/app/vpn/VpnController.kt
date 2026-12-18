package com.focusguard.app.vpn

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.focusguard.app.data.ConfigStore
import com.focusguard.app.data.DomainState
import com.focusguard.app.system.Alarms
import com.focusguard.core.lock.IntegrityKind
import com.focusguard.core.net.BlockedLookup
import com.focusguard.core.net.RecentLookups
import com.focusguard.core.policy.DomainPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class VpnController(
    private val context: Context,
    private val domain: StateFlow<DomainState?>,
    private val configStore: ConfigStore,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val toWall: (Long) -> Long = { it },
    private val onIntegrity: (IntegrityKind) -> Unit = {},
) {
    private val main = Handler(Looper.getMainLooper())
    private val recent = RecentLookups()
    private val _status = MutableStateFlow(WebStatus())
    private val _desired = MutableStateFlow<Desired>(Desired.Loading)
    private val _recentLookups = MutableStateFlow<List<BlockedLookup>>(emptyList())

    val status: StateFlow<WebStatus> = _status.asStateFlow()
    val desired: StateFlow<Desired> = _desired.asStateFlow()
    val recentLookups: StateFlow<List<BlockedLookup>> = _recentLookups.asStateFlow()

    @Volatile var filtering: Boolean = false
        private set

    private var serviceAlive = false
    private var tunnelUp = false
    private var alwaysOn = false
    private var failed = false
    private var revoked = false
    private var scheduledEdge: Long? = null
    private var privateDnsHost: String? = null
    private var captive = false
    private var dotFailing = false

    fun start() {
        scope.launch(Dispatchers.Main) { domain.collect { sync() } }
        watchPrivateDns()
    }

    fun filterPolicy(): DomainPolicy = domain.value?.policy?.takeIf { filtering } ?: DomainPolicy.EMPTY

    fun sync() {
        val domainState = domain.value ?: return
        val c = domainState.config
        val p = domainState.policy
        val now = clock()
        val hasRules = !p.isEmpty
        val custom = c.customDns.isSet
        val on = c.webBlocking && !revoked
        val enabled = on && (hasRules || custom)
        val active = enabled && (custom || p.isActive(now))
        scheduleEdge(if (enabled) p.nextChangeAt(now) else null)
        val previousPrivateDns = privateDnsHost
        privateDnsHost = readPrivateDnsHost()
        if (privateDnsHost != null && previousPrivateDns == null && domainState.lockedWebsites) onIntegrity(IntegrityKind.PRIVATE_DNS_CHANGED)
        val consent = serviceAlive || hasConsent()
        val consented = consent || !enabled
        val wantFilter = active && !failed && privateDnsHost == null && consented
        val keepAlwaysOn = alwaysOn && serviceAlive
        filtering = on && !failed && privateDnsHost == null
        val run = wantFilter || keepAlwaysOn
        val strict = wantFilter && (c.strictDns || domainState.lockStrict)
        val servers = if (filtering) c.customDns.servers else emptyList()
        val dotHost = if (filtering) c.customDns.dotHost else null
        _desired.value = if (run) Desired.Run(TunnelSpec(strict = strict, custom = servers, dotHost = dotHost)) else Desired.Stop
        if (run && !serviceAlive) startService()
        val state = when {
            !hasRules && !custom -> WebState.NO_RULES
            !on -> WebState.OFF
            failed -> WebState.FAILED
            privateDnsHost != null -> WebState.PRIVATE_DNS
            !consented -> WebState.NEEDS_PERMISSION
            !active -> WebState.WAITING
            tunnelUp -> WebState.ON
            else -> WebState.STARTING
        }
        _status.value = WebStatus(
            state = state,
            until = if ((state == WebState.ON || state == WebState.STARTING) && !custom) p.activeUntil(now) else null,
            nextStart = if (state == WebState.WAITING) p.nextChangeAt(now) else null,
            privateDnsHost = privateDnsHost,
            strict = c.strictDns || domainState.lockStrict,
            locked = domainState.lockedWebsites,
            strictLocked = domainState.lockStrict,
            activeLists = if (active && p.isActive(now)) p.activeLists(now).map { it.listName }.distinct() else emptyList(),
            alwaysOn = alwaysOn,
            consented = consent,
            customDns = c.customDns.servers.size,
            captive = captive,
            encryptedDns = c.customDns.encrypted,
            encryptedDnsFailing = c.customDns.encrypted && dotFailing && !captive,
        )
    }

    fun onCaptive(value: Boolean) {
        if (captive == value) return
        captive = value
        sync()
    }

    fun onEncryptedDns(reachable: Boolean) {
        if (dotFailing == !reachable) return
        dotFailing = !reachable
        sync()
    }

    fun onServiceStarted(alwaysOn: Boolean) {
        serviceAlive = true
        this.alwaysOn = alwaysOn
        sync()
    }

    fun onTunnel(up: Boolean) {
        tunnelUp = up
        if (up) failed = false
        sync()
    }

    fun onServiceStopped() {
        serviceAlive = false
        tunnelUp = false
        alwaysOn = false
        dotFailing = false
        sync()
    }

    fun onRevoked() {
        revoked = true
        tunnelUp = false
        alwaysOn = false
        if (domain.value?.lockedWebsites == true) onIntegrity(IntegrityKind.WEBSITE_BLOCKING_STOPPED)
        else scope.launch { configStore.update { it.copy(webBlocking = false) } }
        VpnNotifications.alert(context, VpnNotifications.Alert.TURNED_OFF)
        sync()
    }

    fun onFailed() {
        failed = true
        tunnelUp = false
        VpnNotifications.alert(context, VpnNotifications.Alert.FAILED)
        sync()
    }

    fun retry() {
        failed = false
        revoked = false
        sync()
    }

    fun recordBlocked(lookup: BlockedLookup) {
        recent.add(lookup)
        _recentLookups.value = recent.snapshot()
    }

    fun clearRecent() {
        recent.clear()
        _recentLookups.value = emptyList()
    }

    fun hasConsent(): Boolean = VpnConsent.of(context) == VpnConsent.Granted

    private fun startService() {
        try {
            ContextCompat.startForegroundService(context, Intent(context, DnsVpnService::class.java))
        } catch (e: IllegalStateException) {
            return
        } catch (e: SecurityException) {
            return
        }
    }

    private fun scheduleEdge(at: Long?) {
        if (at == scheduledEdge) return
        scheduledEdge = at
        val intent = PendingIntent.getBroadcast(
            context, 0, Intent(context, VpnAlarmReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (at == null) Alarms.cancel(context, intent) else Alarms.setExact(context, toWall(at), intent)
    }

    fun forgetScheduledEdge() {
        scheduledEdge = null
    }

    private fun readPrivateDnsHost(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return null
        return try {
            connectivity.getLinkProperties(connectivity.activeNetwork)?.privateDnsServerName
        } catch (e: SecurityException) {
            null
        }
    }

    private fun watchPrivateDns() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                if (linkProperties.privateDnsServerName != privateDnsHost) sync()
            }

            override fun onLost(network: Network) = sync()
        }
        try {
            connectivity.registerDefaultNetworkCallback(callback, main)
        } catch (e: SecurityException) {
            return
        } catch (e: RuntimeException) {
            return
        }
    }
}
