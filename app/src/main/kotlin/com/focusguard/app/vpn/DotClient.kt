package com.focusguard.app.vpn

import android.net.Network
import android.os.SystemClock
import com.focusguard.core.model.CustomDnsInput
import com.focusguard.core.net.Dot
import com.focusguard.core.net.DotBackoff
import com.focusguard.core.net.DotPending
import com.focusguard.core.net.QueryContext
import com.focusguard.core.net.Tunnel
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

data class DotTarget(val host: String, val addresses: List<InetAddress>, val network: Network?)

class DotClient(
    private val protect: (Socket) -> Boolean,
    private val deliver: (QueryContext, ByteArray?) -> Unit,
    private val onReachable: (Boolean) -> Unit,
    private val secure: (Socket, String, Int) -> Socket = ::tls,
    private val resolve: (DotTarget) -> List<InetAddress> = ::bootstrap,
    private val port: Int = Dot.PORT,
    private val queryTimeoutMs: Long = QUERY_TIMEOUT_MS,
    private val idleMs: Long = IDLE_MS,
    private val connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val maxQueued: Int = Tunnel.MAX_PENDING,
    private val usable: (InetAddress) -> Boolean = { CustomDnsInput.problem(it) == null },
) {
    private class Connection(val socket: Socket, val output: OutputStream)

    private val executor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "focusguard-dot").apply { isDaemon = true }
    }
    private val pending = DotPending<QueryContext>()
    private val backoff = DotBackoff()
    private val queued = AtomicInteger(0)
    private var target: DotTarget? = null
    private var connection: Connection? = null
    private var resolved: Pair<DotTarget, List<InetAddress>>? = null
    private var resolvedAt = 0L
    private var reachable: Boolean? = null
    private var idle: ScheduledFuture<*>? = null
    private var timeout: ScheduledFuture<*>? = null

    @Volatile
    private var closed = false

    @Volatile
    private var connecting: Socket? = null

    fun submit(context: QueryContext, target: DotTarget): Boolean {
        if (closed) return false
        if (queued.incrementAndGet() > maxQueued) {
            queued.decrementAndGet()
            return false
        }
        val accepted = run {
            queued.decrementAndGet()
            send(context, target)
        }
        if (!accepted) queued.decrementAndGet()
        return accepted
    }

    fun close() {
        closed = true
        connecting?.let(::closeQuietly)
        run {
            idle?.cancel(false)
            timeout?.cancel(false)
            connection?.let { closeQuietly(it.socket) }
            connection = null
            pending.drain()
            target = null
        }
        executor.shutdown()
    }

    private fun run(task: () -> Unit): Boolean = try {
        executor.execute(task)
        true
    } catch (e: RejectedExecutionException) {
        false
    }

    private fun send(context: QueryContext, next: DotTarget) {
        if (closed) return
        if (next != target) {
            disconnect()
            target = next
            backoff.succeeded()
            reachable = null
        }
        val message = context.query.message
        val originalId = Dot.idOf(message) ?: return deliver(context, null)
        repeat(SEND_ATTEMPTS) {
            val reused = connection != null
            val conn = connection ?: connect(next) ?: return deliver(context, null)
            val wireId = pending.add(context, originalId, clock() + queryTimeoutMs) ?: return deliver(context, null)
            try {
                conn.output.write(Dot.frame(Dot.withId(message, wireId)))
                conn.output.flush()
                armTimeout()
                idle?.cancel(false)
                idle = null
                return
            } catch (e: IOException) {
                pending.take(wireId)
                disconnect()
                if (!reused || closed) return deliver(context, null)
            }
        }
        deliver(context, null)
    }

    private fun connect(next: DotTarget): Connection? {
        if (closed || !backoff.ready(clock())) return null
        val addresses = interleave(next.addresses.ifEmpty { lookup(next).filter(usable) })
        for (address in addresses.take(MAX_ADDRESSES)) {
            if (closed) return null
            val conn = open(address, next) ?: continue
            connection = conn
            backoff.succeeded()
            report(true)
            reader(conn)
            return conn
        }
        backoff.failed(clock())
        resolved = null
        report(false)
        return null
    }

    private fun open(address: InetAddress, next: DotTarget): Connection? {
        val socket = Socket()
        if (!protect(socket)) {
            closeQuietly(socket)
            return null
        }
        connecting = socket
        return try {
            if (closed) throw IOException("closed")
            next.network?.bindSocket(socket)
            socket.connect(InetSocketAddress(address, port), connectTimeoutMs)
            socket.soTimeout = connectTimeoutMs
            val secured = secure(socket, next.host, port)
            secured.soTimeout = 0
            secured.tcpNoDelay = true
            Connection(secured, secured.getOutputStream())
        } catch (e: IOException) {
            closeQuietly(socket)
            null
        } catch (e: SecurityException) {
            closeQuietly(socket)
            null
        } catch (e: IllegalArgumentException) {
            closeQuietly(socket)
            null
        } finally {
            connecting = null
        }
    }

    private fun lookup(next: DotTarget): List<InetAddress> {
        val now = clock()
        resolved?.let { (cachedFor, addresses) -> if (cachedFor == next && now - resolvedAt < RESOLVE_TTL_MS) return addresses }
        val addresses = try {
            resolve(next)
        } catch (e: IOException) {
            emptyList()
        } catch (e: SecurityException) {
            emptyList()
        } catch (e: IllegalArgumentException) {
            emptyList()
        }
        if (addresses.isNotEmpty()) {
            resolved = next to addresses
            resolvedAt = now
        }
        return addresses
    }

    private fun reader(conn: Connection) {
        Thread({
            try {
                val input = DataInputStream(conn.socket.getInputStream())
                while (!conn.socket.isClosed) {
                    val length = input.readUnsignedShort()
                    if (length < MIN_REPLY || length > MAX_REPLY) throw IOException("bad frame length $length")
                    val frame = ByteArray(length)
                    input.readFully(frame)
                    run { receive(conn, frame) }
                }
            } catch (e: IOException) {
                run { if (connection === conn) disconnect() }
            }
        }, "focusguard-dot-read").apply {
            isDaemon = true
            start()
        }
    }

    private fun receive(conn: Connection, frame: ByteArray) {
        if (connection !== conn) return
        val id = Dot.idOf(frame) ?: return
        val entry = pending.take(id) ?: return
        deliver(entry.item, Dot.withId(frame, entry.originalId))
        if (pending.isEmpty()) scheduleIdle()
    }

    private fun armTimeout() {
        if (timeout?.isDone == false) return
        val wait = ((pending.nextDeadline() ?: return) - clock()).coerceAtLeast(0)
        timeout = executor.schedule({ expire() }, wait, TimeUnit.MILLISECONDS)
    }

    private fun expire() {
        timeout = null
        val gone = pending.expire(clock())
        gone.forEach { deliver(it.item, null) }
        if (gone.isNotEmpty()) disconnect() else armTimeout()
    }

    private fun scheduleIdle() {
        idle?.cancel(false)
        idle = executor.schedule({ if (pending.isEmpty()) disconnect() }, idleMs, TimeUnit.MILLISECONDS)
    }

    private fun disconnect() {
        idle?.cancel(false)
        idle = null
        timeout?.cancel(false)
        timeout = null
        connection?.let { closeQuietly(it.socket) }
        connection = null
        pending.drain().forEach { deliver(it.item, null) }
    }

    private fun report(ok: Boolean) {
        if (reachable == ok) return
        reachable = ok
        onReachable(ok)
    }

    private fun closeQuietly(socket: Socket) {
        try {
            socket.close()
        } catch (e: IOException) {
            return
        }
    }

    companion object {
        const val QUERY_TIMEOUT_MS = 5_000L
        const val IDLE_MS = 20_000L
        const val CONNECT_TIMEOUT_MS = 3_000
        const val RESOLVE_TTL_MS = 10 * 60_000L
        const val MIN_REPLY = 12
        const val MAX_REPLY = 16_384
        private const val MAX_ADDRESSES = CustomDnsInput.MAX_SERVERS
        private const val SEND_ATTEMPTS = 2

        fun interleave(addresses: List<InetAddress>): List<InetAddress> {
            val (v6, v4) = addresses.partition { it is Inet6Address }
            if (v6.isEmpty() || v4.isEmpty()) return addresses
            val (first, second) = if (addresses.first() is Inet6Address) v6 to v4 else v4 to v6
            return (0 until maxOf(first.size, second.size)).flatMap { listOfNotNull(first.getOrNull(it), second.getOrNull(it)) }
        }

        fun tls(socket: Socket, host: String, port: Int): Socket {
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val ssl = factory.createSocket(socket, host, port, true) as SSLSocket
            try {
                ssl.soTimeout = socket.soTimeout
                val params = ssl.sslParameters
                params.endpointIdentificationAlgorithm = "HTTPS"
                params.serverNames = listOf(SNIHostName(host))
                params.protocols = ssl.supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
                ssl.sslParameters = params
                ssl.startHandshake()
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, ssl.session)) throw SSLPeerUnverifiedException("certificate does not match $host")
                return ssl
            } catch (e: IOException) {
                ssl.close()
                throw e
            } catch (e: IllegalArgumentException) {
                ssl.close()
                throw e
            }
        }

        fun bootstrap(target: DotTarget): List<InetAddress> =
            target.network?.getAllByName(target.host)?.toList() ?: InetAddress.getAllByName(target.host).toList()
    }
}
