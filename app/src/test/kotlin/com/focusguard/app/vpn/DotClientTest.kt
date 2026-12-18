package com.focusguard.app.vpn

import com.focusguard.core.net.Dns
import com.focusguard.core.net.DnsParse
import com.focusguard.core.net.QueryContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.OutputStream
import java.io.InputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DotClientTest {
    private val loopback = InetAddress.getByName("127.0.0.1")
    private val replies = LinkedBlockingQueue<Pair<QueryContext, ByteArray?>>()
    private val reachability = LinkedBlockingQueue<Boolean>()
    private var protectedSockets = 0
    private val clients = ArrayList<DotClient>()
    private val servers = ArrayList<ServerSocket>()

    @After fun closeEverything() {
        clients.forEach(DotClient::close)
        servers.forEach(ServerSocket::close)
    }

    private fun query(id: Int, name: String): QueryContext {
        val qname = name.split('.').flatMap { listOf(it.length.toByte()) + it.encodeToByteArray().toList() } + 0.toByte()
        val bytes = byteArrayOf((id ushr 8).toByte(), id.toByte(), 1, 0, 0, 1, 0, 0, 0, 0, 0, 0) + qname.toByteArray() + byteArrayOf(0, 1, 0, 1)
        val parsed = Dns.parseQuery(bytes, 0, bytes.size) as DnsParse.Query
        return QueryContext(4, ByteArray(4), 5353, ByteArray(4), parsed.query, clampTtl = false, upstream = null)
    }

    private fun client(
        port: Int,
        resolve: (DotTarget) -> List<InetAddress> = { emptyList() },
        idleMs: Long = 20_000,
        secure: (Socket, String, Int) -> Socket = { socket, _, _ -> socket },
        clock: () -> Long = System::currentTimeMillis,
        queryTimeoutMs: Long = 2_000,
        maxQueued: Int = 256,
    ): DotClient =
        DotClient(
            protect = { synchronized(this) { protectedSockets++ }; true },
            deliver = { context, reply -> replies.add(context to reply) },
            onReachable = { reachability.add(it) },
            secure = secure,
            resolve = resolve,
            port = port,
            queryTimeoutMs = queryTimeoutMs,
            idleMs = idleMs,
            connectTimeoutMs = 1_000,
            clock = clock,
            maxQueued = maxQueued,
            usable = { true },
        ).also(clients::add)

    private val accepted = AtomicInteger(0)

    private fun echoServer(frame: (ByteArray) -> ByteArray? = { it }): ServerSocket {
        val server = ServerSocket(0, 50, loopback).also(servers::add)
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (e: Exception) { return@thread }
                accepted.incrementAndGet()
                thread(isDaemon = true) {
                    try {
                        val input = DataInputStream(socket.getInputStream())
                        val output = DataOutputStream(socket.getOutputStream())
                        while (true) {
                            val message = ByteArray(input.readUnsignedShort())
                            input.readFully(message)
                            val reply = frame(message) ?: continue
                            if (reply.size >= 12) {
                                reply[2] = (reply[2].toInt() or 0x80).toByte()
                                reply[3] = 0x80.toByte()
                            }
                            output.writeShort(reply.size)
                            output.write(reply)
                            output.flush()
                        }
                    } catch (e: Exception) {
                        socket.close()
                    }
                }
            }
        }
        return server
    }

    private class FlakySocket(private val inner: Socket, private val failAfterWrites: Int) : Socket() {
        private var writes = 0
        override fun getInputStream(): InputStream = inner.getInputStream()
        override fun getOutputStream(): OutputStream = object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()))
            override fun write(b: ByteArray, off: Int, len: Int) {
                if (++writes > failAfterWrites) throw IOException("connection went stale")
                inner.getOutputStream().write(b, off, len)
            }
            override fun flush() = inner.getOutputStream().flush()
        }
        override fun setSoTimeout(timeout: Int) { inner.soTimeout = timeout }
        override fun setTcpNoDelay(on: Boolean) { inner.tcpNoDelay = on }
        override fun isClosed(): Boolean = inner.isClosed
        override fun close() = inner.close()
    }

    private fun server(answer: Boolean = true, onClosed: () -> Unit = {}): ServerSocket {
        val server = ServerSocket(0, 50, loopback).also(servers::add)
        thread(isDaemon = true) {
            val socket = try { server.accept() } catch (e: Exception) { return@thread }
            val input = DataInputStream(socket.getInputStream())
            val output = DataOutputStream(socket.getOutputStream())
            try {
                while (true) {
                    val length = input.readUnsignedShort()
                    val message = ByteArray(length)
                    input.readFully(message)
                    if (!answer) continue
                    message[2] = (message[2].toInt() or 0x80).toByte()
                    message[3] = 0x80.toByte()
                    synchronized(output) {
                        output.writeShort(message.size)
                        output.write(message)
                        output.flush()
                    }
                }
            } catch (e: EOFException) {
                onClosed()
            } catch (e: Exception) {
                onClosed()
            }
        }
        return server
    }

    private fun next(): Pair<QueryContext, ByteArray?> = assertNotNull(replies.poll(5, TimeUnit.SECONDS), "a reply or failure is always delivered")

    @Test fun queriesTravelFramedAndComeBackWithTheirOwnIds() {
        val server = server()
        val dot = client(server.localPort)
        val target = DotTarget("dns.example.com", listOf(loopback), null)
        val first = query(0x4242, "example.com")
        val second = query(0x4242, "example.org")
        assertTrue(dot.submit(first, target))
        assertTrue(dot.submit(second, target))
        val got = listOf(next(), next()).associate { it.first to it.second }
        assertEquals(setOf(first, second), got.keys, "two queries with the same id over one connection are both answered")
        got.forEach { (context, reply) ->
            assertNotNull(reply)
            assertEquals(0x4242, ((reply[0].toInt() and 0xFF) shl 8) or (reply[1].toInt() and 0xFF))
            assertTrue(Dns.isReplyTo(context.query, reply, reply.size))
        }
        assertEquals(true, reachability.poll(1, TimeUnit.SECONDS))
        assertEquals(1, protectedSockets, "one protected connection is reused")
    }

    @Test fun anUnreachableServerFailsFastAndReportsIt() {
        val closed = ServerSocket(0, 1, loopback).let { val port = it.localPort; it.close(); port }
        val dot = client(closed)
        val target = DotTarget("dns.example.com", listOf(loopback), null)
        dot.submit(query(1, "example.com"), target)
        assertNull(next().second)
        assertEquals(false, reachability.poll(1, TimeUnit.SECONDS))
        val started = System.currentTimeMillis()
        dot.submit(query(2, "example.com"), target)
        assertNull(next().second)
        assertTrue(System.currentTimeMillis() - started < 500, "during the backoff nothing is retried")
        assertTrue(protectedSockets >= 1)
    }

    @Test fun aNameOnlyServerIsLookedUpOnce() {
        val server = server()
        var lookups = 0
        val dot = client(server.localPort, resolve = { lookups++; listOf(loopback) })
        val target = DotTarget("dns.example.com", emptyList(), null)
        dot.submit(query(7, "example.com"), target)
        assertNotNull(next().second)
        dot.submit(query(8, "example.com"), target)
        assertNotNull(next().second)
        assertEquals(1, lookups)
    }

    @Test fun anUnansweredQueryTimesOutWithAFailure() {
        val server = server(answer = false)
        val dot = client(server.localPort)
        dot.submit(query(9, "example.com"), DotTarget("dns.example.com", listOf(loopback), null))
        assertNull(next().second)
    }

    @Test fun anIdleConnectionIsClosed() {
        val closedByClient = LinkedBlockingQueue<Boolean>()
        val server = server(onClosed = { closedByClient.add(true) })
        val dot = client(server.localPort, idleMs = 200)
        dot.submit(query(10, "example.com"), DotTarget("dns.example.com", listOf(loopback), null))
        assertNotNull(next().second)
        assertEquals(true, closedByClient.poll(3, TimeUnit.SECONDS), "no connection stays open once lookups stop")
        assertFalse(replies.isNotEmpty())
    }

    @Test fun aSlowFailedConnectBacksOffFromWhenItEnded() {
        val server = echoServer()
        var now = 0L
        var attempts = 0
        val dot = client(server.localPort, clock = { now }, secure = { _, _, _ ->
            attempts++
            now += 3_000
            throw IOException("handshake timed out")
        })
        val target = DotTarget("dns.example.com", listOf(loopback), null)
        dot.submit(query(1, "example.com"), target)
        assertNull(next().second)
        now += 500
        dot.submit(query(2, "example.com"), target)
        assertNull(next().second)
        assertEquals(1, attempts, "the backoff starts when the slow attempt ended, not when it began")
    }

    @Test fun aSlowHandshakeDoesNotExpireTheQueryItWasFor() {
        val server = echoServer()
        var now = 0L
        val dot = client(server.localPort, clock = { now }, secure = { socket, _, _ ->
            now += 6_000
            socket
        })
        dot.submit(query(3, "example.com"), DotTarget("dns.example.com", listOf(loopback), null))
        assertNotNull(next().second, "the query's timeout starts after the connection is ready")
    }

    @Test fun aSilentConnectionIsDroppedEvenWhileLookupsKeepComing() {
        val server = echoServer { null }
        val dot = client(server.localPort, queryTimeoutMs = 400)
        val target = DotTarget("dns.example.com", listOf(loopback), null)
        repeat(8) {
            dot.submit(query(100 + it, "example.com"), target)
            Thread.sleep(200)
        }
        Thread.sleep(600)
        assertTrue(accepted.get() >= 2, "a timeout replaces the dead connection instead of feeding it forever")
    }

    @Test fun aStaleReusedConnectionIsRetriedOnceOnAFreshOne() {
        val server = echoServer()
        var connections = 0
        val dot = client(server.localPort, secure = { socket, _, _ -> if (connections++ == 0) FlakySocket(socket, failAfterWrites = 1) else socket })
        val target = DotTarget("dns.example.com", listOf(loopback), null)
        dot.submit(query(11, "example.com"), target)
        assertNotNull(next().second)
        dot.submit(query(12, "example.com"), target)
        assertNotNull(next().second, "the write failure is retried on a new connection")
        assertEquals(2, connections)
    }

    @Test fun badFrameLengthsDropTheConnectionInsteadOfSpinning() {
        listOf(ByteArray(0), ByteArray(DotClient.MAX_REPLY + 1)).forEach { bad ->
            replies.clear()
            val server = echoServer { bad }
            val dot = client(server.localPort)
            val started = System.currentTimeMillis()
            dot.submit(query(13, "example.com"), DotTarget("dns.example.com", listOf(loopback), null))
            assertNull(next().second)
            assertTrue(System.currentTimeMillis() - started < 1_500, "fails at once rather than waiting for the timeout")
        }
    }

    @Test fun switchingServersReportsTheNewOnesFailureToo() {
        val closed = ServerSocket(0, 1, loopback).let { val port = it.localPort; it.close(); port }
        val dot = client(closed)
        dot.submit(query(14, "example.com"), DotTarget("a.example.com", listOf(loopback), null))
        assertNull(next().second)
        assertEquals(false, reachability.poll(1, TimeUnit.SECONDS))
        dot.submit(query(15, "example.com"), DotTarget("b.example.com", listOf(loopback), null))
        assertNull(next().second)
        assertEquals(false, reachability.poll(1, TimeUnit.SECONDS), "a different server starts fresh, so its failure is reported")
    }

    @Test fun lookedUpAddressesThatCanNotBeServersAreSkipped() {
        val server = echoServer()
        val dot = DotClient(
            protect = { true },
            deliver = { context, reply -> replies.add(context to reply) },
            onReachable = {},
            secure = { socket, _, _ -> socket },
            resolve = { listOf(loopback) },
            port = server.localPort,
            connectTimeoutMs = 1_000,
            clock = System::currentTimeMillis,
        ).also(clients::add)
        dot.submit(query(17, "example.com"), DotTarget("dns.example.com", emptyList(), null))
        assertNull(next().second, "a name that points at this phone is never used")
        assertEquals(0, accepted.get())
    }

    @Test fun mixedAddressFamiliesAreTriedInTurns() {
        val v4a = InetAddress.getByName("192.0.2.1")
        val v4b = InetAddress.getByName("192.0.2.2")
        val v6a = InetAddress.getByName("2001:db8::1")
        val v6b = InetAddress.getByName("2001:db8::2")
        assertEquals(listOf(v4a, v6a, v4b, v6b), DotClient.interleave(listOf(v4a, v4b, v6a, v6b)))
        assertEquals(listOf(v6a, v4a, v6b), DotClient.interleave(listOf(v6a, v6b, v4a)))
        assertEquals(listOf(v4a, v4b), DotClient.interleave(listOf(v4a, v4b)))
    }

    @Test fun aBlockedNetworkCanNotPileUpQueries() {
        val server = echoServer()
        val gate = CountDownLatch(1)
        val dot = client(server.localPort, maxQueued = 2, secure = { socket, _, _ ->
            gate.await(5, TimeUnit.SECONDS)
            socket
        })
        val target = DotTarget("dns.example.com", listOf(loopback), null)
        val results = (1..6).map { dot.submit(query(200 + it, "example.com"), target) }
        gate.countDown()
        assertTrue(results.contains(false), "the queue is bounded")
    }

    @Test fun closingAbortsAConnectionThatIsStillHandshaking() {
        val server = ServerSocket(0, 50, loopback).also(servers::add)
        val peerClosed = CountDownLatch(1)
        thread(isDaemon = true) {
            val socket = try { server.accept() } catch (e: Exception) { return@thread }
            try {
                while (socket.getInputStream().read() >= 0) continue
            } catch (e: Exception) {
                Unit
            }
            peerClosed.countDown()
        }
        val dot = DotClient(
            protect = { true },
            deliver = { _, _ -> },
            onReachable = {},
            port = server.localPort,
            connectTimeoutMs = 10_000,
            clock = System::currentTimeMillis,
        )
        dot.submit(query(16, "example.com"), DotTarget("dns.example.com", listOf(loopback), null))
        Thread.sleep(300)
        dot.close()
        assertTrue(peerClosed.await(2, TimeUnit.SECONDS), "close() doesn't wait for a stuck handshake to time out")
    }
}
