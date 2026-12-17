package com.focusguard.app.vpn

import com.focusguard.core.net.Dns
import com.focusguard.core.net.DnsParse
import com.focusguard.core.net.QueryContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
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

    private fun client(port: Int, resolve: (DotTarget) -> List<InetAddress> = { emptyList() }, idleMs: Long = 20_000): DotClient =
        DotClient(
            protect = { protectedSockets++; true },
            deliver = { context, reply -> replies.add(context to reply) },
            onReachable = { reachability.add(it) },
            secure = { socket, _, _ -> socket },
            resolve = resolve,
            port = port,
            queryTimeoutMs = 2_000,
            idleMs = idleMs,
            connectTimeoutMs = 1_000,
            clock = System::currentTimeMillis,
        ).also(clients::add)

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
}
