package com.focusguard.app.vpn

import android.net.Network
import android.os.SystemClock
import com.focusguard.core.net.Dot
import com.focusguard.core.net.DotBackoff
import com.focusguard.core.net.DotPending
import com.focusguard.core.net.QueryContext
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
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
) {
    private class Connection(val socket: Socket, val output: OutputStream)

    private val executor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "focusguard-dot").apply { isDaemon = true }
    }
    private val pending = DotPending<QueryContext>()
    private val backoff = DotBackoff()
    private var target: DotTarget? = null
    private var connection: Connection? = null
    private var resolved: Pair<DotTarget, List<InetAddress>>? = null
    private var resolvedAt = 0L
    private var reachable: Boolean? = null
    private var idle: ScheduledFuture<*>? = null
    private var timeout: ScheduledFuture<*>? = null
    private var closed = false

    fun submit(context: QueryContext, target: DotTarget): Boolean = run { send(context, target) }

    fun close() {
        run {
            closed = true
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
        }
        val now = clock()
        val conn = connection ?: connect(next, now)
        if (conn == null) {
            deliver(context, null)
            return
        }
        val message = context.query.message
        val originalId = Dot.idOf(message) ?: return deliver(context, null)
        val wireId = pending.add(context, originalId, now + queryTimeoutMs) ?: return deliver(context, null)
        try {
            conn.output.write(Dot.frame(Dot.withId(message, wireId)))
            conn.output.flush()
        } catch (e: IOException) {
            disconnect()
            return
        }
        armTimeout()
        idle?.cancel(false)
        idle = null
    }

    private fun connect(next: DotTarget, now: Long): Connection? {
        if (!backoff.ready(now)) return null
        val addresses = next.addresses.ifEmpty { lookup(next, now) }
        for (address in addresses.take(MAX_ADDRESSES)) {
            val conn = open(address, next) ?: continue
            connection = conn
            backoff.succeeded()
            report(true)
            reader(conn)
            return conn
        }
        backoff.failed(now)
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
        return try {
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
        }
    }

    private fun lookup(next: DotTarget, now: Long): List<InetAddress> {
        resolved?.let { (cachedFor, addresses) -> if (cachedFor == next && now - resolvedAt < RESOLVE_TTL_MS) return addresses }
        val addresses = try {
            resolve(next)
        } catch (e: IOException) {
            emptyList()
        } catch (e: SecurityException) {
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
        if (gone.isNotEmpty() && pending.isEmpty()) disconnect()
        if (!pending.isEmpty()) armTimeout()
    }

    private fun scheduleIdle() {
        idle?.cancel(false)
        idle = executor.schedule({ if (pending.isEmpty()) disconnect() }, idleMs, TimeUnit.MILLISECONDS)
    }

    private fun disconnect() {
        idle?.cancel(false)
        idle = null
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
        private const val MAX_ADDRESSES = 2

        fun tls(socket: Socket, host: String, port: Int): Socket {
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val ssl = factory.createSocket(socket, host, port, true) as SSLSocket
            val params = ssl.sslParameters
            params.endpointIdentificationAlgorithm = "HTTPS"
            params.serverNames = listOf(SNIHostName(host))
            params.protocols = ssl.supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
            ssl.sslParameters = params
            ssl.startHandshake()
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, ssl.session)) {
                ssl.close()
                throw SSLPeerUnverifiedException("certificate does not match $host")
            }
            return ssl
        }

        fun bootstrap(target: DotTarget): List<InetAddress> =
            target.network?.getAllByName(target.host)?.toList() ?: InetAddress.getAllByName(target.host).toList()
    }
}
