package app.nira.browser

import androidx.test.platform.app.InstrumentationRegistry
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** A small website inside the test, including the dirty tricks real ones play. */
class Site : AutoCloseable {
    private val socket = ServerSocket(0)
    val root = "http://127.0.0.1:${socket.localPort}"
    val pages = HashMap<String, String>()
    val files = HashMap<String, ByteArray>()
    val asked = CopyOnWriteArrayList<String>()
    val big = ByteArray(6_000_000) { (it * 31 + it / 977).toByte() }

    init { thread(isDaemon = true) { while (!socket.isClosed) runCatching { val s = socket.accept(); thread(isDaemon = true) { runCatching { s.use(::serve) } } } } }

    private fun serve(s: Socket) {
        val lines = s.getInputStream().bufferedReader().let { r -> generateSequence { r.readLine()?.ifEmpty { null } }.toList() }
        val path = lines.firstOrNull()?.split(' ')?.getOrNull(1)?.substringBefore('?') ?: return
        val range = lines.firstOrNull { it.startsWith("Range:", true) }?.substringAfter('=')?.substringBefore('-')?.trim()?.toIntOrNull()
        val head = lines[0].startsWith("HEAD")
        asked += path + (range?.let { "@$it" } ?: "")
        val out = s.getOutputStream()
        val page = pages[path]
        when {
            page != null -> send(out, "text/html; charset=utf-8", page.toByteArray(), null, head)
            path in files -> send(out, "application/octet-stream", files.getValue(path), null, head)
            path == "/tool.apk" -> send(out, "application/vnd.android.package-archive", ByteArray(2000), null, head, "Content-Disposition: attachment; filename=tool.apk\r\n")
            path == "/report.pdf" -> send(out, "application/vnd.android.package-archive", ByteArray(2000), null, head)
            path == "/big.zip" -> send(out, "application/zip", big, range, head, slow = true)
            else -> {
                val data = runCatching { InstrumentationRegistry.getInstrumentation().context.assets.open(path.drop(1)).readBytes() }.getOrNull()
                if (data == null) out.write("HTTP/1.1 404 No\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                else send(out, when (path.substringAfterLast('.')) { "mp4" -> "video/mp4"; "m3u8" -> "application/vnd.apple.mpegurl"; "vtt" -> "text/vtt"; else -> "video/mp2t" }, data, range, head)
            }
        }
        out.flush()
    }

    private fun send(out: OutputStream, type: String, data: ByteArray, from: Int?, head: Boolean, extra: String = "", slow: Boolean = false) {
        val at = from ?: 0
        val status = if (from == null) "200 OK" else "206 Partial Content\r\nContent-Range: bytes $at-${data.size - 1}/${data.size}"
        out.write("HTTP/1.1 $status\r\nContent-Type: $type\r\nAccept-Ranges: bytes\r\nContent-Length: ${data.size - at}\r\n${extra}Connection: close\r\n\r\n".toByteArray())
        if (head) return
        if (!slow) return out.write(data, at, data.size - at)
        var i = at
        while (i < data.size) { val n = minOf(100_000, data.size - i); out.write(data, i, n); out.flush(); i += n; Thread.sleep(60) }
    }

    override fun close() = socket.close()
}
