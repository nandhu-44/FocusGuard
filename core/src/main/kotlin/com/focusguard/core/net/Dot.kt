package com.focusguard.core.net

object Dot {
    const val PORT = 853
    const val MAX_MESSAGE = 65_535
    private const val HEADER = 12

    fun frame(message: ByteArray): ByteArray {
        require(message.size in HEADER..MAX_MESSAGE)
        val out = ByteArray(message.size + 2)
        out[0] = (message.size ushr 8).toByte()
        out[1] = message.size.toByte()
        message.copyInto(out, 2)
        return out
    }

    fun idOf(message: ByteArray, length: Int = message.size): Int? {
        if (length < HEADER || message.size < length) return null
        return ((message[0].toInt() and 0xFF) shl 8) or (message[1].toInt() and 0xFF)
    }

    fun withId(message: ByteArray, id: Int, length: Int = message.size): ByteArray {
        val out = message.copyOf(length)
        out[0] = (id ushr 8).toByte()
        out[1] = id.toByte()
        return out
    }
}

class DotPending<T>(private val capacity: Int = DEFAULT_CAPACITY) {
    class Entry<T>(val item: T, val originalId: Int, val deadline: Long)

    private val entries = LinkedHashMap<Int, Entry<T>>()
    private var next = 1

    val size: Int get() = entries.size

    fun isEmpty(): Boolean = entries.isEmpty()

    fun add(item: T, originalId: Int, deadline: Long): Int? {
        if (entries.size >= capacity) return null
        repeat(ID_SPACE) {
            val id = next
            next = if (next == ID_SPACE - 1) 1 else next + 1
            if (id !in entries) {
                entries[id] = Entry(item, originalId, deadline)
                return id
            }
        }
        return null
    }

    fun take(id: Int): Entry<T>? = entries.remove(id)

    fun expire(now: Long): List<Entry<T>> {
        val gone = entries.filterValues { now >= it.deadline }
        gone.keys.forEach(entries::remove)
        return gone.values.toList()
    }

    fun drain(): List<Entry<T>> = entries.values.toList().also { entries.clear() }

    fun nextDeadline(): Long? = entries.values.minOfOrNull { it.deadline }

    companion object {
        const val DEFAULT_CAPACITY = 256
        private const val ID_SPACE = 65_536
    }
}

class DotBackoff(private val baseMs: Long = BASE_MS, private val maxMs: Long = MAX_MS) {
    private var failures = 0
    private var retryAt = Long.MIN_VALUE

    val failing: Boolean get() = failures > 0

    fun ready(now: Long): Boolean = now >= retryAt

    fun failed(now: Long) {
        failures++
        retryAt = now + minOf(maxMs, baseMs shl minOf(failures - 1, SHIFT_CAP))
    }

    fun succeeded() {
        failures = 0
        retryAt = Long.MIN_VALUE
    }

    companion object {
        const val BASE_MS = 1_000L
        const val MAX_MS = 30_000L
        private const val SHIFT_CAP = 10
    }
}
