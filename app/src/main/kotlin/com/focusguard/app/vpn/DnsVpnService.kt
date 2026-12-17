package com.focusguard.app.vpn

import com.focusguard.app.system.attempt
import android.os.SystemClock
import com.focusguard.core.net.EmptyUpstreamGuard
import com.focusguard.core.net.IpLiteral
import com.focusguard.core.net.QueryContext
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.OsConstants
import com.focusguard.app.FocusGuardApp
import com.focusguard.app.MainActivity
import com.focusguard.app.R
import com.focusguard.core.net.DnsEngine
import com.focusguard.core.net.Tunnel
import com.focusguard.core.net.Upstreams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicReference

class DnsVpnService : VpnService() {

    private val main = Handler(Looper.getMainLooper())
    private val upstream = AtomicReference(UpstreamNetwork.NONE)
    private lateinit var controller: VpnController
    private var scope: CoroutineScope? = null
    private var tunnel: ParcelFileDescriptor? = null
    private var loop: TunLoop? = null
    private var thread: Thread? = null
    private var tunnelStrict: Boolean? = null
    private var custom: List<InetAddress> = emptyList()
    private var dotHost: String? = null
    private var captive = false
    private val emptyGuard = EmptyUpstreamGuard()
    private var linkServers: List<InetAddress>? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var collecting = false
    private var inForeground = false

    internal val currentUpstream: UpstreamNetwork get() = upstream.get()

    override fun onCreate() {
        super.onCreate()
        controller = (application as FocusGuardApp).graph.vpnController
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        watchNetwork()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!promote()) {
            stopSelf()
            return START_NOT_STICKY
        }
        controller.onServiceStarted(alwaysOn = isAlwaysOnVpn())
        (application as FocusGuardApp).graph.watchController.sync()
        if (!collecting) {
            collecting = true
            scope?.launch { controller.desired.collect(::apply) }
            scope?.launch { controller.status.collect { if (inForeground) VpnNotifications.update(this@DnsVpnService, it) } }
        }
        return START_STICKY
    }

    override fun onRevoke() {
        teardown()
        controller.onRevoked()
        leaveForeground()
        stopSelf()
    }

    override fun onDestroy() {
        scope?.cancel()
        scope = null
        teardown()
        unwatchNetwork()
        leaveForeground()
        controller.onServiceStopped()
        super.onDestroy()
    }

    internal fun apply(desired: Desired) {
        val spec = when (desired) {
            Desired.Loading -> return
            Desired.Stop -> {
                teardown()
                leaveForeground()
                stopSelf()
                return
            }
            is Desired.Run -> desired.spec
        }
        useCustom(spec.custom.mapNotNull(IpLiteral::parse), spec.dotHost)
        if (tunnel != null && tunnelStrict == spec.strict) return
        teardown()
        when (establish(spec)) {
            Outcome.UP -> controller.onTunnel(up = true)
            Outcome.NOT_PREPARED -> {
                leaveForeground()
                stopSelf()
            }
            Outcome.FAILED -> controller.onFailed()
        }
    }

    private enum class Outcome { UP, NOT_PREPARED, FAILED }

    private fun establish(spec: TunnelSpec): Outcome {
        val builder = Builder()
            .setSession(getString(R.string.vpn_session))
            .setMtu(Tunnel.MTU)
            .addAddress(Tunnel.ADDRESS4, 32)
            .addAddress(Tunnel.ADDRESS6, 128)
            .addRoute(Tunnel.DNS4, 32)
            .addRoute(Tunnel.DNS6, 128)
            .addDnsServer(Tunnel.DNS4)
            .addDnsServer(Tunnel.DNS6)
            .setBlocking(false)
            .setConfigureIntent(openApp())
            .allowFamily(OsConstants.AF_INET)
            .allowFamily(OsConstants.AF_INET6)
            .setUnderlyingNetworks(null)
        if (spec.strict) {
            Tunnel.PUBLIC_RESOLVERS_V4.forEach { builder.addRoute(it, 32) }
            Tunnel.PUBLIC_RESOLVERS_V6.forEach { builder.addRoute(it, 128) }
        }
        try {
            builder.addDisallowedApplication(packageName)
        } catch (e: PackageManager.NameNotFoundException) {
            return Outcome.FAILED
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) builder.setMetered(false)
        val descriptor = try {
            builder.establish()
        } catch (e: IllegalStateException) {
            return Outcome.FAILED
        } catch (e: IllegalArgumentException) {
            return Outcome.FAILED
        } catch (e: SecurityException) {
            return Outcome.FAILED
        } ?: return Outcome.NOT_PREPARED
        val engine = DnsEngine(
            Tunnel.dnsServers,
            if (spec.strict) Tunnel.publicResolvers else emptySet(),
            controller::filterPolicy,
            { upstream.get().validated },
            controller::recordBlocked,
        )
        val tunLoop = try {
            TunLoop(descriptor, engine, upstream::get, ::protect, onNoServers = ::recheckUpstream, newDot = ::newDotClient) {
                main.post { if (tunnel === descriptor) controller.onFailed() }
            }
        } catch (e: ErrnoException) {
            close(descriptor)
            return Outcome.FAILED
        }
        tunnel = descriptor
        tunnelStrict = spec.strict
        loop = tunLoop
        thread = Thread(tunLoop, "focusguard-dns").apply {
            isDaemon = true
            start()
        }
        return Outcome.UP
    }

    private fun teardown() {
        val stopping = loop
        stopping?.stop()
        try {
            thread?.join(JOIN_TIMEOUT_MS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        loop = null
        thread = null
        tunnel?.let(::close)
        stopping?.close()
        tunnel = null
        tunnelStrict = null
    }

    private fun close(descriptor: ParcelFileDescriptor) {
        try {
            descriptor.close()
        } catch (e: IOException) {
            return
        }
    }

    private fun promote(): Boolean {
        val notification = VpnNotifications.status(this, controller.status.value)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(VpnNotifications.STATUS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(VpnNotifications.STATUS_ID, notification)
            }
            inForeground = true
            true
        } catch (e: IllegalStateException) {
            false
        } catch (e: SecurityException) {
            false
        }
    }

    private fun leaveForeground() {
        if (!inForeground) return
        inForeground = false
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun isAlwaysOnVpn(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && (isAlwaysOn || isLockdownEnabled)

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun watchNetwork() {
        val connectivity = getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = refresh(connectivity, network)

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = refresh(connectivity, network, linkProperties)

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
                refresh(connectivity, network, capabilities = capabilities)

            override fun onLost(network: Network) {
                if (upstream.get().network == network) {
                    upstream.set(UpstreamNetwork.NONE)
                    linkServers = null
                    captive = false
                    controller.onCaptive(false)
                }
            }
        }
        try {
            connectivity.registerDefaultNetworkCallback(callback, main)
            networkCallback = callback
        } catch (e: RuntimeException) {
            return
        }
        try {
            connectivity.activeNetwork?.let { refresh(connectivity, it) }
        } catch (e: SecurityException) {
            return
        }
    }

    internal fun useCustom(next: List<InetAddress>, host: String? = null) {
        if (next == custom && host == dotHost) return
        custom = next
        dotHost = host
        if (host == null) controller.onEncryptedDns(reachable = true)
        val current = upstream.get()
        current.network?.let { upstream.set(upstreamFor(it, current.validated)) }
    }

    private fun recheckUpstream() {
        if (!emptyGuard.due(SystemClock.elapsedRealtime())) return
        main.post {
            val connectivity = getSystemService(ConnectivityManager::class.java) ?: return@post
            val network = upstream.get().network ?: connectivity.activeNetwork ?: return@post
            attempt { refresh(connectivity, network) }
        }
    }

    private fun upstreamFor(network: Network, validated: Boolean): UpstreamNetwork {
        val host = dotHost
        if (host != null && !captive) {
            val addresses = if (custom.isEmpty()) emptyList() else Upstreams.choose(custom, linkServers)
            return UpstreamNetwork(network, emptyList(), validated, forced = true, dot = DotTarget(host, addresses, network))
        }
        return UpstreamNetwork(network, Upstreams.choose(custom, linkServers, captive), validated, forced = Upstreams.forced(custom, captive))
    }

    private fun newDotClient(deliver: (QueryContext, ByteArray?) -> Unit): DotClient =
        DotClient(
            protect = { socket -> protect(socket) },
            deliver = deliver,
            onReachable = { ok -> main.post { controller.onEncryptedDns(ok) } },
        )

    private fun refresh(
        connectivity: ConnectivityManager,
        network: Network,
        linkProperties: LinkProperties? = connectivity.getLinkProperties(network),
        capabilities: NetworkCapabilities? = connectivity.getNetworkCapabilities(network),
    ) {
        linkServers = linkProperties?.dnsServers
        val validated = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ?: upstream.get().validated
        val sameNetwork = network == upstream.get().network
        captive = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) ?: (captive && sameNetwork)
        upstream.set(upstreamFor(network, validated))
        controller.onCaptive(captive)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && linkProperties?.privateDnsServerName != null) controller.sync()
    }

    private fun unwatchNetwork() {
        val callback = networkCallback ?: return
        networkCallback = null
        try {
            getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(callback)
        } catch (e: IllegalArgumentException) {
            return
        }
    }

    companion object {
        private const val JOIN_TIMEOUT_MS = 1000L
    }
}
