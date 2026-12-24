package app.nira.browser.shields

import android.content.Context
import app.nira.browser.BuildConfig
import app.nira.browser.data.Settings
import app.nira.browser.web.UrlTools
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/** Ad and tracker blocking for the whole app. Safe to call from any thread. */
class Shields(private val context: Context, private val settings: Settings) {
    class Cosmetics(val hide: List<String>, val exceptions: JSONArray, val script: String, val skipGeneric: Boolean)

    private val lock = ReentrantReadWriteLock()
    private var engine = 0L
    private val custom = File(context.filesDir, "shields-${BuildConfig.VERSION_CODE}.dat")

    val ready get() = lock.read { engine != 0L }

    /** Slow (reads ~12 MB): call from a background thread. */
    fun start() {
        // Lists compiled by an earlier version of the app are of no use to this one.
        context.filesDir.listFiles { f -> f.name.startsWith("shields-") && f != custom }?.forEach { it.delete() }
        val updated = if (custom.exists()) NativeShields.load(map(custom), asset("resources.dat")) else 0L
        swap(if (updated != 0L) updated else NativeShields.load(asset("engine.dat"), asset("resources.dat")))
    }

    private fun swap(fresh: Long) = lock.write {
        val old = engine
        engine = fresh
        if (old != 0L) NativeShields.free(old)
    }

    fun enabledFor(pageUrl: String) =
        settings.shieldsOn && UrlTools.host(pageUrl).let { it.isNotEmpty() && it !in settings.shieldsOffHosts }

    /** null = allow, "" = block, "data:…" = answer with this stand-in. */
    fun check(url: String, page: String, kinds: List<String>): String? {
        if (!enabledFor(page)) return null
        return lock.read {
            if (engine == 0L) null else kinds.firstNotNullOfOrNull { NativeShields.check(engine, url, page, it) }
        }
    }

    fun cosmetics(page: String): Cosmetics? {
        if (!enabledFor(page)) return null
        val json = lock.read { if (engine == 0L) null else NativeShields.cosmetic(engine, page) } ?: return null
        val o = JSONObject(json)
        return Cosmetics(o.getJSONArray("hide").strings(), o.getJSONArray("exceptions"), o.getString("script"), o.getBoolean("generichide"))
    }

    /** Which of these class names and ids belong to ads. */
    fun generic(classes: JSONArray, ids: JSONArray, exceptions: JSONArray): List<String> {
        val query = JSONObject().put("classes", classes).put("ids", ids).put("exceptions", exceptions).toString()
        val json = lock.read { if (engine == 0L) null else NativeShields.generic(engine, query) } ?: return emptyList()
        return JSONArray(json).strings()
    }

    /** Fetches fresh lists, compiles them here on the phone and starts using them. Throws on failure. */
    fun update() {
        val dir = File(context.cacheDir, "lists").apply { deleteRecursively(); mkdirs() }
        try {
            val files = LISTS.mapIndexed { i, url -> File(dir, "$i.txt").also { fetch(url, it) } }
            check(files.sumOf { it.length() } > 2_000_000) { "lists look incomplete" }
            val part = File(custom.path + ".part")
            check(NativeShields.compile(files.map { it.path }.toTypedArray(), part.path)) { "compile failed" }
            val fresh = NativeShields.load(map(part), asset("resources.dat"))
            check(fresh != 0L) { "load failed" }
            swap(fresh)
            check(part.renameTo(custom)) { "could not keep the lists" }
            settings.shieldsUpdatedAt = System.currentTimeMillis()
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun fetch(url: String, to: File) {
        for (left in 2 downTo 0) {
            try { return fetchOnce(url, to) } catch (e: java.io.IOException) { if (left == 0) throw e }
            Thread.sleep(1000)
        }
    }

    private fun fetchOnce(url: String, to: File) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20_000
        c.readTimeout = 30_000
        try {
            check(c.responseCode == 200) { "$url answered ${c.responseCode}" }
            c.inputStream.use { input -> to.outputStream().use { input.copyTo(it) } }
        } finally {
            c.disconnect()
        }
    }

    // Mapped, not read: the data never touches the Java heap. Assets must be stored uncompressed (noCompress "dat").
    private fun map(file: File): ByteBuffer = FileInputStream(file).channel.use { it.map(FileChannel.MapMode.READ_ONLY, 0, it.size()) }

    private fun asset(name: String): ByteBuffer = context.assets.openFd("shields/$name").use { fd ->
        FileInputStream(fd.fileDescriptor).channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length)
    }

    private companion object {
        val LISTS = listOf(
            "https://easylist.to/easylist/easylist.txt",
            "https://easylist.to/easylist/easyprivacy.txt",
            "https://ublockorigin.github.io/uAssets/filters/filters.min.txt",
            "https://ublockorigin.github.io/uAssets/filters/quick-fixes.min.txt",
            "https://ublockorigin.github.io/uAssets/filters/unbreak.min.txt",
            "https://raw.githubusercontent.com/brave/adblock-lists/master/brave-unbreak.txt",
            "https://raw.githubusercontent.com/easylist-thailand/easylist-thailand/master/subscription/easylist-thailand.txt",
        )
    }
}

fun JSONArray.strings(): List<String> = (0 until length()).map { getString(it) }
