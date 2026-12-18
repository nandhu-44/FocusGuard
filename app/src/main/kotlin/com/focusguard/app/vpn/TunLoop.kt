package com.focusguard.app.vpn

import android.net.Network
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import com.focusguard.core.net.DnsEngine
import com.focusguard.core.net.Poll
import com.focusguard.core.net.QueryContext
import com.focusguard.core.net.SocketEvent
import com.focusguard.core.net.TunAction
import com.focusguard.core.net.Tunnel
import com.focusguard.core.net.UpstreamAttempts
import com.focusguard.core.net.Upstreams
import java.io.FileDescriptor
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ConcurrentLinkedQueue

data class UpstreamNetwork(
    val network: Network?,
    val servers: List<InetAddress>,
    val validated: Boolean,
    val forced: Boolean = false,
    val dot: DotTarget? = null,
) {
    fun serversFor(resolver: InetAddress?): List<InetAddress> = Upstreams.forQuery(resolver, servers, forced)

    companion object {
        val NONE = UpstreamNetwork(null, emptyList(), false)
    }
}

class TunLoop(
    private val tunnel: ParcelFileDescriptor,
    private val engine: DnsEngine,
    private val upstream: () -> UpstreamNetwork,
    private val protect: (DatagramSocket) -> Boolean,
    private val onNoServers: () -> Unit = {},
    private val newDot: ((deliver: (QueryContext, ByteArray?) -> Unit) -> DotClient)? = null,
    private val onFatal: (Throwable) -> Unit,
) : Runnable {
    private class Pending(
        val context: QueryContext,
        val socket: DatagramSocket,
        val descriptor: ParcelFileDescriptor,
        val attempts: UpstreamAttempts,
    ) {
        var delivered = 0
    }

    private val wake: Array<FileDescriptor> = Os.pipe()
    private val pending = ArrayList<Pending>()
    private val dotReplies = ConcurrentLinkedQueue<Pair<QueryContext, ByteArray?>>()
    private var dot: DotClient? = null
    private val wakeLock = Any()
    private var wakeClosed = false
    private var packetFailures = 0

    @Volatile private var running = true

    fun stop() {
        running = false
        wakeUp()
    }

    private fun wakeUp() {
        synchronized(wakeLock) {
            if (wakeClosed) return
            try {
                Os.write(wake[1], byteArrayOf(1), 0, 1)
            } catch (e: ErrnoException) {
                return
            } catch (e: IOException) {
                return
            }
        }
    }

    private fun deliverDot(context: QueryContext, reply: ByteArray?) {
        if (!running) return
        dotReplies.add(context to reply)
        wakeUp()
    }

    private fun drainDot() {
        var next = dotReplies.poll()
        while (next != null) {
            val (context, reply) = next
            write(reply?.let { engine.onUpstreamReply(context, it, it.size) } ?: engine.onUpstreamFailed(context))
            next = dotReplies.poll()
        }
    }

    override fun run() {
        val buffer = ByteArray(BUFFER_SIZE)
        try {
            while (running) {
                val polled = pending.toList()
                val fds = Array(2 + polled.size) { StructPollfd() }
                fds[0].watch(tunnel.fileDescriptor)
                fds[1].watch(wake[0])
                polled.forEachIndexed { i, p -> fds[2 + i].watch(p.descriptor.fileDescriptor) }
                if (!poll(fds, timeoutMs(polled))) continue
                if (!running) break
                if (fds[1].revents.toInt() != 0) drainWake(buffer)
                drainDot()
                val tunnelEvents = fds[0].revents.toInt()
                if (Poll.broken(tunnelEvents)) throw IOException("tunnel closed")
                polled.forEachIndexed { i, p ->
                    when (Poll.upstream(fds[2 + i].revents.toInt())) {
                        SocketEvent.READABLE -> receive(p, buffer)
                        SocketEvent.BROKEN -> finish(p, engine.onUpstreamFailed(p.context))
                        SocketEvent.IDLE -> Unit
                    }
                }
                if (tunnelEvents and Poll.IN != 0) readTunnel(buffer)
                serviceTimers(SystemClock.elapsedRealtime())
            }
        } catch (e: ErrnoException) {
            if (running) onFatal(e)
        } catch (e: IOException) {
            if (running) onFatal(e)
        } catch (e: RuntimeException) {
            if (running) onFatal(e)
        } finally {
            pending.forEach(::close)
            pending.clear()
            dot?.close()
            dot = null
        }
    }

    fun close() {
        synchronized(wakeLock) {
            if (wakeClosed) return
            wakeClosed = true
            wake.forEach { fd -> closeQuietly(fd) }
        }
    }

    private fun StructPollfd.watch(descriptor: FileDescriptor) {
        fd = descriptor
        events = Poll.IN.toShort()
    }

    private fun poll(fds: Array<StructPollfd>, timeout: Int): Boolean = try {
        Os.poll(fds, timeout)
        true
    } catch (e: ErrnoException) {
        if (e.errno != OsConstants.EINTR) throw e
        false
    }

    private fun timeoutMs(polled: List<Pending>): Int {
        val next = polled.minOfOrNull { it.attempts.nextWakeAt() } ?: return -1
        return (next - SystemClock.elapsedRealtime()).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
    }

    private fun drainWake(buffer: ByteArray) {
        try {
            Os.read(wake[0], buffer, 0, 64)
        } catch (e: ErrnoException) {
            return
        }
    }

    private fun readTunnel(buffer: ByteArray) {
        repeat(MAX_READS_PER_WAKE) {
            val length = try {
                Os.read(tunnel.fileDescriptor, buffer, 0, buffer.size)
            } catch (e: ErrnoException) {
                if (e.errno == OsConstants.EAGAIN || e.errno == OsConstants.EINTR) return
                throw e
            }
            if (length <= 0) return
            handle(buffer, length)
        }
    }

    private fun handle(buffer: ByteArray, length: Int) {
        val action = try {
            engine.onTunPacket(buffer, length, System.currentTimeMillis()).also { packetFailures = 0 }
        } catch (e: RuntimeException) {
            if (++packetFailures >= MAX_PACKET_FAILURES) throw e
            return
        }
        when (action) {
            TunAction.Drop -> Unit
            is TunAction.Reply -> write(action.packet)
            is TunAction.Forward -> forward(action.context)
        }
    }

    private fun forward(context: QueryContext) {
        val network = upstream()
        val target = network.dot
        val factory = newDot
        if (target == null) {
            dot?.close()
            dot = null
        }
        if (target != null && factory != null) {
            val client = dot ?: factory(::deliverDot).also { dot = it }
            if (!client.submit(context, target)) write(engine.onUpstreamFailed(context))
            return
        }
        val servers = network.serversFor(context.upstream)
        if (servers.isEmpty() || pending.size >= Tunnel.MAX_PENDING) {
            if (servers.isEmpty()) onNoServers()
            write(engine.onUpstreamFailed(context))
            return
        }
        val socket = try {
            DatagramSocket()
        } catch (e: IOException) {
            write(engine.onUpstreamFailed(context))
            return
        }
        if (!protect(socket)) {
            socket.close()
            write(engine.onUpstreamFailed(context))
            return
        }
        try {
            network.network?.let { bind(it, socket) }
            socket.soTimeout = 1
            val entry = Pending(context, socket, ParcelFileDescriptor.fromDatagramSocket(socket), UpstreamAttempts(servers, SystemClock.elapsedRealtime()))
            pending += entry
            send(entry, SystemClock.elapsedRealtime())
        } catch (e: IOException) {
            socket.close()
            write(engine.onUpstreamFailed(context))
        }
    }

    private fun bind(network: Network, socket: DatagramSocket) {
        try {
            network.bindSocket(socket)
        } catch (e: IOException) {
            return
        }
    }

    private fun send(entry: Pending, now: Long) {
        val message = entry.context.query.message
        var server = entry.attempts.due(now)
        while (server != null) {
            try {
                entry.socket.send(DatagramPacket(message, message.size, server, DnsEngine.DNS_PORT))
                entry.delivered++
                return
            } catch (e: IOException) {
                entry.attempts.sendFailed(now)
            }
            server = entry.attempts.due(now)
        }
        if (entry.delivered == 0 && !entry.attempts.hasMoreServers()) finish(entry, engine.onUpstreamFailed(entry.context))
    }

    private fun receive(entry: Pending, buffer: ByteArray) {
        if (entry !in pending) return
        val packet = DatagramPacket(buffer, buffer.size)
        try {
            entry.socket.receive(packet)
        } catch (e: IOException) {
            return
        }
        if (!entry.attempts.accepts(packet.address)) return
        val reply = engine.onUpstreamReply(entry.context, buffer, packet.length) ?: return
        finish(entry, reply)
    }

    private fun serviceTimers(now: Long) {
        pending.toList().forEach { entry ->
            if (entry.attempts.isExpired(now)) finish(entry, engine.onUpstreamFailed(entry.context))
            else send(entry, now)
        }
    }

    private fun finish(entry: Pending, reply: ByteArray) {
        if (!pending.remove(entry)) return
        close(entry)
        write(reply)
    }

    private fun close(entry: Pending) {
        try {
            entry.descriptor.close()
        } catch (e: IOException) {
            entry.socket.close()
            return
        }
        entry.socket.close()
    }

    private fun write(packet: ByteArray) {
        try {
            Os.write(tunnel.fileDescriptor, packet, 0, packet.size)
        } catch (e: ErrnoException) {
            if (e.errno == OsConstants.EAGAIN || e.errno == OsConstants.EINTR || e.errno == OsConstants.EMSGSIZE) return
            throw e
        }
    }

    private fun closeQuietly(fd: FileDescriptor) {
        try {
            Os.close(fd)
        } catch (e: ErrnoException) {
            return
        }
    }

    companion object {
        private const val BUFFER_SIZE = 32767
        private const val MAX_READS_PER_WAKE = 64
        private const val MAX_PACKET_FAILURES = 20
    }
}
