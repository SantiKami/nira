package app.nira.browser.download

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * Fetches one file over several connections at once. A list beside it says which pieces are there, so it can go on after a break.
 * @param tag what the site calls this version of the file; pieces of two versions don't fit together
 * @param span the most to ask for at once
 * @param open asks for a part of the file: the first byte, and the one after the last
 */
class Pieces(private val file: File, private val list: File, private val total: Long, tag: String?, private val span: Long = Long.MAX_VALUE, private val open: (Long, Long) -> HttpURLConnection) {
    private enum class State { FREE, BUSY, DONE }

    private val size = maxOf(SMALLEST, total / 512)
    private val states = Array(((total + size - 1) / size).toInt()) { State.FREE }
    private val fetched = AtomicLong()
    private val live: MutableSet<HttpURLConnection> = ConcurrentHashMap.newKeySet()
    @Volatile private var stopped = false
    @Volatile private var trouble: Throwable? = null

    init {
        val head = "$total $size ${tag.orEmpty()}"
        val lines = if (list.exists() && file.length() == total) list.readLines() else emptyList()
        if (lines.firstOrNull() == head) lines.drop(1).mapNotNull(String::toIntOrNull).filter { it in states.indices }.distinct().forEach { states[it] = State.DONE; fetched.addAndGet(length(it)) }
        else {
            list.writeText(head + "\n")
            RandomAccessFile(file, "rw").use { it.setLength(0); it.setLength(total) }
        }
    }

    /**
     * @param first a connection that already delivers the file from its start, up to [span]; some links work only once
     * @param wanted false ends the work, for example after a pause
     */
    fun fetch(count: Int, first: HttpURLConnection, wanted: () -> Boolean, onProgress: (Long) -> Unit) {
        round(count, first, wanted, onProgress)
        // Someone may have been turned away after the others had gone home. One more look at what is left, over a single connection.
        if (!stopped && left()) round(1, null, wanted, onProgress)
        check(!stopped) { "stopped" }
        if (left()) throw trouble ?: IOException("connection closed early")
    }

    private fun left() = synchronized(states) { states.any { it != State.DONE } }

    private fun round(count: Int, first: HttpURLConnection?, wanted: () -> Boolean, onProgress: (Long) -> Unit) {
        val begin = if (first == null) -1 else synchronized(states) { if (states[0] == State.FREE) { states[0] = State.BUSY; 0 } else -1 }
        val workers = (0 until count.coerceIn(1, states.size)).map { n ->
            thread(name = "piece-$n") { try { if (n == 0 && begin == 0) work(first, 0) else work(null, take()) } catch (e: Throwable) { trouble = e } }
        }
        if (begin < 0) first?.disconnect()
        while (true) {
            (workers.firstOrNull { it.isAlive } ?: break).join(300)
            if (!wanted()) { stopped = true; live.forEach { runCatching { it.disconnect() } } } else onProgress(fetched.get())
        }
    }

    private fun work(first: HttpURLConnection?, start: Int) {
        var ready = first
        var piece = start
        var misses = 0
        var some = false
        while (piece >= 0 && !stopped) {
            var part = 0L
            var c: HttpURLConnection? = null
            var clean = false
            try {
                val from = piece * size
                val until = if (span < total - from) maxOf(from + span, from + length(piece)) else total
                c = ready ?: open(from, until).also { check(it.responseCode == 206 && total(it) == total) { "HTTP ${it.responseCode}" } }
                ready = null
                live += c
                val input = c.inputStream
                val buffer = ByteArray(64 * 1024)
                RandomAccessFile(file, "rw").use { out ->
                    while (piece >= 0) {
                        out.seek(piece * size)
                        while (part < length(piece)) {
                            if (stopped) throw IOException("stopped")
                            val n = input.read(buffer, 0, minOf(buffer.size.toLong(), length(piece) - part).toInt())
                            if (n < 0) throw IOException("connection closed early")
                            out.write(buffer, 0, n); part += n; fetched.addAndGet(n.toLong())
                        }
                        part = 0; misses = 0; some = true
                        clean = (piece + 1L) * size >= until
                        piece = done(piece, (piece + 2L) * size <= until || until == total)
                    }
                }
                piece = take()
            } catch (e: Exception) {
                // Someone else may get this piece in the meantime.
                fetched.addAndGet(-part)
                if (piece >= 0) synchronized(states) { states[piece] = State.FREE }
                // A site that allows fewer connections: the others do the work.
                if (stopped || !some || ++misses > 3) throw e
                Thread.sleep(1000L * misses)
                piece = take()
            } finally { c?.let { live -= it; if (!clean) it.disconnect() } }
        }
    }

    /** Where the most is left to do. Behind someone who is busy only the second half, as that one goes on reading. */
    private fun take(): Int = synchronized(states) {
        var best = -1; var most = 0; var i = 0
        while (i < states.size) {
            val from = i
            while (i < states.size && states[i] == State.FREE) i++
            if (i - from > most) { most = i - from; best = from }
            i++
        }
        if (best > 0 && states[best - 1] == State.BUSY) best += most / 2
        if (best >= 0) states[best] = State.BUSY
        best
    }

    /** @return the piece after it if nobody has that one and the same connection can go on */
    private fun done(piece: Int, more: Boolean): Int = synchronized(states) {
        states[piece] = State.DONE
        list.appendText("$piece\n")
        (piece + 1).takeIf { more && it < states.size && states[it] == State.FREE }?.also { states[it] = State.BUSY } ?: -1
    }

    private fun length(piece: Int) = minOf(size, total - piece * size)

    companion object {
        /** Says how fast it goes, a few times a second. */
        fun speed(show: (done: Long, speed: Long) -> Unit): (Long) -> Unit {
            var mark = System.nanoTime(); var before = -1L
            return { done ->
                val dt = System.nanoTime() - mark
                if (before < 0) { show(done, 0); before = done; mark = System.nanoTime() }
                else if (dt > 400_000_000) { show(done, (done - before).coerceAtLeast(0) * 1_000_000_000 / dt); before = done; mark = System.nanoTime() }
            }
        }

        private const val SMALLEST = 1L shl 20
        /** Less than this isn't worth a second connection. */
        const val WORTH = 2 * SMALLEST

        /** The size of the whole file, when the site can hand out parts of it; otherwise 0. */
        fun total(c: HttpURLConnection) = c.getHeaderField("Content-Range")?.substringAfter('/')?.trim()?.toLongOrNull() ?: 0
    }
}
