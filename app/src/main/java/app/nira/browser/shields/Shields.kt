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
    // What this phone fetched since the last version of the app. Any of it can be missing or broken: what came with the app then takes its place.
    private val mine = "${BuildConfig.VERSION_CODE}"
    private val custom = File(context.filesDir, "shields-$mine.dat")
    /** The last good copy of every list, for the day one of them can't be had. */
    private val copies = File(context.filesDir, "lists-$mine")
    private val helpers get() = context.filesDir.listFiles { f -> f.name.startsWith("helpers-$mine-") && f.name.endsWith(".dat") }?.maxByOrNull { it.lastModified() }

    val ready get() = lock.read { engine != 0L }

    /** Slow (reads ~12 MB): call from a background thread. */
    fun start() {
        // Lists compiled by an earlier version of the app are of no use to this one.
        val old = Regex("(shields|helpers|lists)-(\\d+).*")
        context.filesDir.listFiles()?.forEach { f -> old.matchEntire(f.name)?.let { if (it.groupValues[2] != mine) f.deleteRecursively() } }
        if (custom.exists()) {
            val fetched = helpers
            val updated = load(custom, fetched).takeIf { it != 0L } ?: load(custom, null).also { if (it != 0L) fetched?.delete() }
            if (updated != 0L) return swap(updated)
            // Broken on this phone: start afresh and let the next update fetch it all again.
            custom.delete(); fetched?.delete(); settings.shieldsUpdatedAt = 0L
        }
        val fetched = helpers
        val shipped = NativeShields.load(asset("engine.dat"), fetched?.let(::map) ?: asset("resources.dat"))
        swap(if (shipped != 0L || fetched == null) shipped else { fetched.delete(); NativeShields.load(asset("engine.dat"), asset("resources.dat")) })
    }

    private fun load(lists: File, helpers: File?): Long =
        runCatching { NativeShields.load(map(lists), helpers?.let(::map) ?: asset("resources.dat")) }.getOrDefault(0L)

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

    /** Fetches fresh lists, compiles them here on the phone and starts using them. Throws on failure; what was in use then stays. */
    fun update() {
        val helpers = runCatching { updateHelpers() }.onFailure { android.util.Log.w("Nira", "helpers", it) }.getOrNull() ?: helpers
        val files = fetchLists()
        check(files.sumOf { it.length() } > 2_000_000) { "lists look incomplete" }
        val part = File(custom.path + ".part")
        check(NativeShields.compile(files.map { it.path }.toTypedArray(), part.path)) { "compile failed" }
        val fresh = load(part, helpers)
        check(fresh != 0L) { "load failed" }
        swap(fresh)
        check(part.renameTo(custom)) { "could not keep the lists" }
        settings.shieldsUpdatedAt = System.currentTimeMillis()
    }

    /** A list that can't be had, or that turns out to be some web page, is replaced by its last good copy, so it never holds up the others. */
    private fun fetchLists(): List<File> {
        copies.mkdirs()
        var failure: Throwable? = null
        var fetched = 0
        val files = LISTS.map { url ->
            val copy = File(copies, "${url.hashCode().toUInt()}.txt")
            val part = File(copy.path + ".part")
            try {
                fetch(url, part)
                check(isList(part)) { "$url is no list" }
                check(part.renameTo(copy)) { "could not keep $url" }
                fetched++
            } catch (e: Exception) {
                part.delete()
                failure = e
                android.util.Log.w("Nira", "list", e)
                if (url == OWN && !copy.exists()) context.assets.open("shields/nira.txt").use { from -> copy.outputStream().use { from.copyTo(it) } }
            }
            copy
        }
        failure?.let { if (fetched * 2 < LISTS.size || files.take(ESSENTIAL).any { f -> !f.exists() }) throw it }
        return files.filter { it.exists() }
    }

    /** The helper scripts of uBlock's newest release, or null if those in use are from it. */
    private fun updateHelpers(): File? {
        val version = latest() ?: return null
        val now = helpers?.name?.removePrefix("helpers-$mine-")?.removeSuffix(".dat") ?: context.assets.open("shields/helpers.version").use { it.readBytes().decodeToString().trim() }
        if (version == now) return null
        val zip = File(context.cacheDir, "helpers.zip")
        val part = File(context.filesDir, "helpers-$mine-new.part")
        try {
            fetch(Helpers.release(version), zip)
            Helpers.make(context, zip.inputStream(), part)
            val old = helpers
            // The same rules must still get their scripts for YouTube, or this release isn't for us.
            val trial = NativeShields.load(asset("engine.dat"), map(part))
            check(trial != 0L) { "helpers can't be read" }
            try { check(NativeShields.cosmetic(trial, "https://m.youtube.com/watch?v=x").orEmpty().length > 20_000) { "helpers don't fit the rules" } } finally { NativeShields.free(trial) }
            val file = File(context.filesDir, "helpers-$mine-$version.dat")
            check(part.renameTo(file)) { "could not keep the helpers" }
            old?.delete()
            return file
        } finally {
            zip.delete(); part.delete()
        }
    }

    private fun latest(): String? {
        val c = URL(Helpers.LATEST).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = false
        c.connectTimeout = 20_000
        c.readTimeout = 30_000
        try { return c.getHeaderField("Location")?.substringAfterLast('/')?.takeIf { it.matches(Regex("[0-9.]{3,20}")) } } finally { c.disconnect() }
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

    companion object {
        /** A sign-in page of some Wi-Fi also answers "200 OK". */
        fun isList(file: File): Boolean = file.length() > 0 && file.bufferedReader().use { r -> r.lineSequence().firstOrNull { it.isNotBlank() } }?.trimStart()?.startsWith('<') == false

        /** Our own rules, from the source code's main branch: a repair there reaches phones without a new version of the app. */
        private const val OWN = "https://raw.githubusercontent.com/SantiKami/nira/main/app/src/main/assets/shields/nira.txt"
        /** The first ones, without which there is no point. */
        private const val ESSENTIAL = 3
        private val LISTS = listOf(
            "https://easylist.to/easylist/easylist.txt",
            "https://easylist.to/easylist/easyprivacy.txt",
            "https://ublockorigin.github.io/uAssets/filters/filters.min.txt",
            "https://ublockorigin.github.io/uAssets/filters/quick-fixes.min.txt",
            "https://ublockorigin.github.io/uAssets/filters/unbreak.min.txt",
            "https://raw.githubusercontent.com/brave/adblock-lists/master/brave-unbreak.txt",
            "https://raw.githubusercontent.com/easylist-thailand/easylist-thailand/master/subscription/easylist-thailand.txt",
            "https://raw.githubusercontent.com/AdguardTeam/FiltersRegistry/master/platforms/extension/ublock/filters/20.txt", // "open in the app" bars
            OWN,
        )
    }
}

fun JSONArray.strings(): List<String> = (0 until length()).map { getString(it) }
