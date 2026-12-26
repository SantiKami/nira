package app.nira.browser.download

import android.content.Context
import android.webkit.CookieManager
import app.nira.browser.nira
import app.nira.browser.web.UrlTools
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/** yt-dlp and FFmpeg, unpacked on first use. All calls block: use a background thread. */
class MediaTool(private val context: Context) {
    private var ready = false

    @Synchronized
    fun prepare() {
        if (ready) return
        YoutubeDL.init(context)
        FFmpeg.init(context)
        knownDir.listFiles { f -> !fresh(f) }?.forEach { it.delete() }
        ready = true
    }

    /**
     * Sites change and an old yt-dlp stops working. So when a site turns us away, get the current
     * build (at most every three hours) and try once more.
     */
    private fun <T> withFreshTool(block: () -> T): T = try { block() } catch (e: YoutubeDLException) {
        val settings = context.nira.settings
        val old = System.currentTimeMillis() - settings.toolCheckedAt > 3 * 3_600_000L
        val message = e.message.orEmpty()
        val worthIt = "unsupported url" !in message.lowercase() && Trouble.from(message) in setOf(Trouble.REFUSED, Trouble.LOGIN, Trouble.UNSUPPORTED, Trouble.OTHER)
        val again = when {
            // One dropped connection shouldn't send anyone back to the start.
            Trouble.from(message) == Trouble.OFFLINE -> true
            old && worthIt -> runCatching { update() }.getOrDefault(false)
            else -> false
        }
        if (again) block() else throw e
    }

    private val asking = ConcurrentHashMap<String, Any>()
    private val checked = ConcurrentHashMap<String, Long>()

    /** Someone who asks for what is being asked already gets that answer. */
    fun look(url: String, referer: String?): List<MediaInfo> = remembered(url, referer) ?: synchronized(asking.getOrPut(url) { Any() }) { remembered(url, referer) ?: withFreshTool { ask(url, referer) } }

    private fun remembered(url: String, referer: String?) = known(url).takeIf { it.exists() && fresh(it) }?.let { f ->
        runCatching { FormatPicker.parse(JSONObject(f.readText()), url, referer, context.nira.settings.subLang) }.getOrNull()?.ifEmpty { null }
    }

    /**
     * Gets the addresses of a video while someone is still choosing.
     * Of some videos YouTube gives the quick way addresses that end after the first megabyte. One question about the end of a file tells; then the long way is needed.
     */
    fun getReady(url: String, referer: String?) {
        look(url, referer)
        if (!UrlTools.isYouTube(url)) return
        synchronized(asking.getOrPut(url) { Any() }) {
            val f = known(url)
            if (!f.exists() || checked[url] == f.lastModified()) return
            val one = FormatPicker.sample(JSONObject(f.readText())) ?: return
            val good = runCatching { connect(one, one.bytes - 1, one.bytes).run { try { responseCode == 206 } finally { disconnect() } } }.getOrDefault(true)
            if (!good) { android.util.Log.i("Nira", "quick addresses end early"); withFreshTool { ask(url, referer, quick = false) } }
            checked[url] = f.lastModified()
        }
    }

    private fun ask(url: String, referer: String?): List<MediaInfo> {
        prepare()
        if (UrlTools.isYouTube(url)) {
            // Working out YouTube's scrambled addresses takes most of the waiting, and there is usually a way without.
            // yt-dlp picks that way itself, so it stays up to date. No good this time? Then the long way, as before.
            val quick = runCatching { ask(url, referer, quick = true) }.onFailure { android.util.Log.i("Nira", "quick look: ${it.message?.take(300)}") }
            quick.getOrNull()?.let { return it }
            if (Trouble.from(quick.exceptionOrNull()?.message) in setOf(Trouble.GONE, Trouble.REGION, Trouble.PROTECTED, Trouble.LIVE, Trouble.CHECK)) quick.getOrThrow()
        }
        return ask(url, referer, quick = false)
    }

    private fun ask(url: String, referer: String?, quick: Boolean): List<MediaInfo> {
        return withCookies(url) { cookies ->
            // Big sites have many addresses and some don't answer; someone is waiting, so move on to the next one soon.
            val request = request(url, referer, cookies, patience = if (quick) 4 else 8, quick)
                .addOption("--dump-single-json").addOption("--no-playlist").addOption("--playlist-items", "1:30")
            val out = YoutubeDL.execute(request, "look-" + UUID.randomUUID()).out
            val start = out.indexOf('{').also { check(it >= 0) { "no media" } }
            val text = out.substring(start)
            val json = JSONObject(text)
            check(!quick || FormatPicker.complete(json)) { "only a part of the formats" }
            // Some sites only hand over the address of a stream; its qualities are one step further.
            val stream = json.str("url")?.takeIf { !json.has("formats") && json.str("ext") in setOf("mpd", "m3u8") && it != url }
            if (stream != null) look(stream, url).map { it.copy(title = json.str("title") ?: it.title, by = json.str("uploader"), thumb = json.str("thumbnail")) }
            else FormatPicker.parse(json, url, referer, context.nira.settings.subLang).ifEmpty { error("no media") }.also { if (!json.has("entries")) known(url).writeText(text) }
        }
    }

    private val knownDir = File(context.cacheDir, "known")
    /** Video addresses expire, usually after hours. */
    private fun fresh(f: File) = System.currentTimeMillis() - f.lastModified() < 30 * 60_000
    fun forget(url: String) { known(url).delete() }

    /**
     * For playing on without the page.
     * @param again what the quick way gave was refused: take the long one
     */
    fun sound(url: String, again: Boolean = false): Sound {
        if (again) withFreshTool { prepare(); ask(url, null, quick = false) } else look(url, null)
        return FormatPicker.sound(JSONObject(known(url).readText()))
    }

    fun forget() { knownDir.deleteRecursively() }

    /** What [look] learned about a page. Using it again saves asking the site a second time. */
    private fun known(url: String) = File(knownDir.apply { mkdirs() }, Integer.toHexString(url.hashCode()) + url.length + ".json")

    /** Runs one job inside [dir]; call again with the same folder to continue where it stopped. */
    fun fetch(job: Job, dir: File, wanted: () -> Boolean, onProgress: (Progress?) -> Unit): File {
        dir.mkdirs()
        if (!fetchDirect(job, dir, wanted, onProgress)) fetchWithTool(job, dir, onProgress)
        return dir.listFiles().orEmpty()
            .filter { it.name.startsWith("media.") && FileNames.mime(it.extension).let { m -> m.startsWith("video/") || m.startsWith("audio/") } && !Regex("\\.f[^.]+\\.\\w+$|\\.temp\\.").containsMatchIn(it.name) }
            .maxByOrNull { it.length() } ?: error("no media file produced")
    }

    /**
     * Fetches the files over several connections without yt-dlp, which would first need seconds to start; it only puts them together.
     * @return false when this way isn't possible; what it left behind is gone then
     */
    private fun fetchDirect(job: Job, dir: File, wanted: () -> Boolean, onProgress: (Progress?) -> Unit): Boolean {
        val youTube = UrlTools.isYouTube(job.source)
        if (!youTube && context.nira.settings.useSiteLogin) return false
        fun begun() = dir.listFiles().orEmpty().filter { it.name.startsWith("direct-") }
        fun giveUp(): Boolean { begun().forEach { it.delete() }; return false }
        val info = known(job.source)
        // Another way was begun by an earlier version.
        if (begun().isEmpty() && dir.listFiles().orEmpty().any { it.name.startsWith("media.") && it.name.endsWith(".part") }) return false
        var thai: Thread? = null
        try {
            for (turn in 1..2) {
                // Chosen from what the page told, so the site may not have been asked yet.
                if (youTube) { if (turn == 1) getReady(job.source, job.referer) else synchronized(asking.getOrPut(job.source) { Any() }) { withFreshTool { ask(job.source, job.referer, quick = false) } } }
                else if (begun().isNotEmpty()) look(job.source, job.referer)
                if (!wanted()) error("stopped")
                if (!info.exists() || !fresh(info)) return giveUp()
                val page = info.copyTo(File(dir, "info.json"), overwrite = true)
                val files = FormatPicker.direct(JSONObject(page.readText()), job) ?: return giveUp()
                // Making subtitles takes a while. The video doesn't have to wait for that.
                if (thai == null) { val copy = page.copyTo(File(dir, "thai.json"), overwrite = true); thai = thread(name = "thai") { runCatching { withThai(job, dir, copy) } } }
                try {
                    get(files, dir, wanted, onProgress)
                } catch (e: Exception) {
                    if (!wanted()) throw e
                    android.util.Log.i("Nira", "direct, turn $turn: $e")
                    // Asked again when the network is back; the pieces stay.
                    if (Trouble.from(e.message) == Trouble.OFFLINE) { if (youTube) info.delete(); throw e }
                    if (turn == 2 || !youTube) return giveUp()
                    continue
                }
                onProgress(null)
                thai.join()
                if (!wanted()) error("stopped")
                prepare()
                // The video is here already; whatever goes wrong with subtitles must not cost it.
                val whole = runCatching { withThai(job, dir, page) }.getOrNull() ?: page
                val ids = files.joinToString("+") { it.id }
                try { run(job, dir, whole, {}, ids) } catch (e: YoutubeDLException) {
                    // Subtitles that can't be put in are left out.
                    if (job.subs == null || !wanted()) throw e
                    android.util.Log.w("Nira", "without subtitles", e)
                    run(job.copy(subs = null), dir, page, {}, ids)
                }
                return true
            }
            return giveUp()
        } finally { thai?.join() }
    }

    private fun get(files: List<Direct>, dir: File, wanted: () -> Boolean, onProgress: (Progress?) -> Unit) {
        var before = 0L
        val all = files.sumOf { it.bytes }.takeIf { files.all { f -> f.bytes > 0 } }
        for (f in files) {
            // The names yt-dlp gives them: it takes what is there.
            val done = File(dir, if (files.size > 1) "media.f${f.id}.${f.ext}" else "media.${f.ext}")
            if (!done.exists()) {
                // YouTube may want the first call to wait a moment.
                while (System.currentTimeMillis() < f.readyAt) { if (!wanted()) error("stopped"); Thread.sleep(100) }
                val part = File(dir, "direct-${f.id}.part")
                val list = File(dir, "direct-${f.id}.pieces")
                // One long request is slowed down by YouTube; yt-dlp too asks for 10 MB at a time.
                val span = if (UrlTools.host(f.url).endsWith(".googlevideo.com")) 10L shl 20 else Long.MAX_VALUE
                val first = connect(f, 0, if (span < f.bytes) span else null)
                try {
                    val total = Pieces.total(first)
                    check(first.responseCode == 206 && total > 0 && (f.bytes == 0L || f.bytes == total)) { "HTTP ${first.responseCode}, $total bytes" }
                    Pieces(part, list, total, first.getHeaderField("Last-Modified"), span) { from, to -> connect(f, from, to) }
                        .fetch(context.nira.settings.connections, first, wanted, Pieces.speed { n, speed -> onProgress(Progress(before + n, all ?: total, speed)) })
                } finally { first.disconnect() }
                check(part.renameTo(done)) { "no room" }
                list.delete()
            }
            before += done.length()
        }
    }

    /** @param to the byte after the last one wanted */
    private fun connect(f: Direct, from: Long, to: Long?) = (URL(f.url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000; readTimeout = 20_000
        f.headers.forEach(::setRequestProperty)
        setRequestProperty("Accept-Encoding", "identity")
        setRequestProperty("Range", "bytes=$from-${to?.let { it - 1 } ?: ""}")
    }

    private fun fetchWithTool(job: Job, dir: File, onProgress: (Progress?) -> Unit) {
        // The answer of this is what is saved from.
        if (UrlTools.isYouTube(job.source)) look(job.source, job.referer)
        val info = known(job.source).takeIf { it.exists() && fresh(it) }
        val quick = info != null && try { prepare(); run(job, dir, withThai(job, dir, info) ?: info, onProgress); true } catch (e: YoutubeDLException) { if (Trouble.from(e.message) == Trouble.CHECK) throw e; info.delete(); false }
        if (!quick) try { withFreshTool { prepare(); run(job, dir, withThai(job, dir, null), onProgress) } } catch (e: YoutubeDLException) {
            // Subtitles that can't be put in are left out.
            if (job.subs == null || !Regex("subtitle|postprocess", RegexOption.IGNORE_CASE).containsMatchIn(e.message.orEmpty())) throw e
            run(job.copy(subs = null), dir, null, onProgress)
        }
    }

    /**
     * Thai subtitles made here from the English ones, handed to yt-dlp as if the site had them.
     * @return the description of the video with those in it; null when they aren't needed or can't be made, as nobody should lose a video over them
     */
    private fun withThai(job: Job, dir: File, info: File?): File? {
        val pack = job.subs ?: return null
        if (!pack.startsWith("auto:") || SubtitlePicker.first(pack) != SubtitlePicker.HERE) return null
        return try {
            // Without a description the quick way has just failed, so ask the long way: its addresses are the ones that work.
            val page = info ?: run { ask(job.source, job.referer, quick = false); known(job.source).takeIf { it.exists() } } ?: return null
            val o = JSONObject(page.readText())
            val from = SubtitlePicker.english(o) ?: return null
            // Kept in the job's folder: a download that goes on later doesn't start over with this.
            val thai = File(dir, "thai.srt")
            if (!thai.exists()) {
                withCookies(job.source) { cookies ->
                    YoutubeDL.execute(sameRoad(request(null, job.referer, cookies), job.source, page).addOption("--load-info-json", page.path).addOption("--skip-download").addOption("--no-playlist")
                        .addOption("--write-subs").addOption("--write-auto-subs").addOption("--sub-langs", from).addOption("--sub-format", "srt/vtt/ttml/best").addOption("--convert-subs", "srt")
                        .addOption("-o", File(dir, "english.%(ext)s").path), job.id)
                }
                val english = dir.listFiles().orEmpty().firstOrNull { it.name.startsWith("english.") && it.extension == "srt" } ?: return null
                val start = System.currentTimeMillis()
                val cues = SubtitleText.parse(english.readText())
                if (cues.isEmpty()) return null
                val text = Translator.start(context).use { t -> SubtitleText.write(SubtitleText.toThai(cues, t::thai)) }
                File(dir, "thai.part").run { writeText(text); renameTo(thai) }
                android.util.Log.i("Nira", "translated ${cues.size} lines in ${System.currentTimeMillis() - start} ms")
            }
            val made = o.optJSONObject("subtitles") ?: JSONObject().also { o.put("subtitles", it) }
            made.put(SubtitlePicker.HERE, JSONArray().put(JSONObject().put("ext", "srt").put("data", thai.readText()).put("url", "about:blank")))
            File(dir, "page.json").apply { writeText(o.toString()) }
        } catch (e: Exception) { if (Trouble.from(e.message) == Trouble.CHECK) throw e; android.util.Log.w("Nira", "no Thai subtitles", e); null } catch (e: LinkageError) { null }
    }

    /** @param formats exactly these, which are in [dir] already */
    private fun run(job: Job, dir: File, info: File?, onProgress: (Progress?) -> Unit, formats: String? = null) {
        withCookies(job.source) { cookies ->
            val r = request(job.source.takeIf { info == null }, job.referer, cookies)
            info?.let { sameRoad(r, job.source, it).addOption("--load-info-json", it.path) }
            r
                .addOption("--no-playlist").addOption("--continue").addOption("--no-mtime").addOption("--newline")
                .addOption("--progress-template", Progress.TEMPLATE)
                .addOption("--concurrent-fragments", context.nira.settings.connections).addOption("--retries", 5).addOption("--fragment-retries", 10)
                .addOption("-f", formats ?: FormatPicker.selector(job))
                .addOption("-o", File(dir, "media.%(ext)s").path)
                .addOption("--embed-metadata")
            if (job.kind == Kind.AUDIO) {
                r.addOption("-x").addOption("--audio-format", job.audio).addOption("--audio-quality", 0)
            } else {
                r.addOption("--merge-output-format", "mp4/mkv")
                job.subs?.let { subs ->
                    r.addOption("--write-subs")
                    if (subs.startsWith("auto:")) r.addOption("--write-auto-subs")
                    r.addOption("--sub-langs", subs.removePrefix("auto:")).addOption("--sub-format", "srt/vtt/ttml/best").addOption("--convert-subs", "srt").addOption("--embed-subs")
                        // WebM can't hold these subtitles. And a missing subtitle must never cost someone the video.
                        .addOption("--remux-video", "webm>mkv").addOption("--ignore-errors")
                }
            }
            YoutubeDL.execute(r, job.id) { _, _, line ->
                Progress.parse(line)?.let(onProgress) ?: if (line.startsWith("[Merger]") || line.startsWith("[ExtractAudio]") || line.startsWith("[EmbedSubtitle]")) onProgress(null) else Unit
            }
        }
    }

    fun stop(id: String) { YoutubeDL.destroyProcessById(id) }

    fun version(): String = runCatching { prepare(); YoutubeDL.versionName(context) ?: YoutubeDL.version(context) }.getOrNull().orEmpty().removePrefix("yt-dlp").trim()

    internal val tool = File(context.noBackupFilesDir, "${YoutubeDL.baseName}/${YoutubeDL.ytdlpDirName}/${YoutubeDL.ytdlpBin}")

    /**
     * The daily build: what yt-dlp's makers advise for most people, as it has the repairs weeks before a numbered release.
     * One that doesn't run on this phone is put back to the one before; the next build gets its own chance.
     * @return true when a newer yt-dlp was installed.
     */
    @Synchronized
    fun update(get: () -> Boolean = { YoutubeDL.updateYoutubeDL(context, YoutubeDL.UpdateChannel.NIGHTLY) == YoutubeDL.UpdateStatus.DONE }): Boolean {
        prepare()
        val before = tool.copyTo(File(context.noBackupFilesDir, "yt-dlp.before"), overwrite = true)
        var good = false
        try {
            val changed = get()
            good = !changed || runs()
            context.nira.settings.toolCheckedAt = System.currentTimeMillis()
            return changed && good
        } finally {
            if (!good) before.copyTo(tool, overwrite = true)
            before.delete()
        }
    }

    private fun runs() = runCatching { YoutubeDL.execute(YoutubeDLRequest(emptyList<String>()).addOption("--version"), "check-" + UUID.randomUUID()).out.isNotBlank() }
        .onFailure { android.util.Log.w("Nira", "this yt-dlp doesn't run here", it) }.getOrDefault(false)

    /** Some home connections lose many IPv4 calls to YouTube and none over IPv6. Costs a few hundredths of a second to find out. */
    private fun newRoadWorks() = runCatching {
        val a = java.net.InetAddress.getAllByName("www.youtube.com").first { it is java.net.Inet6Address }
        java.net.Socket().use { it.connect(java.net.InetSocketAddress(a, 443), 700) }
    }.isSuccess

    /** YouTube's addresses are for the one who asked. Asked over IPv6, then fetched over IPv4, they may be refused, or wait 20 seconds for a lost call. */
    private fun sameRoad(r: YoutubeDLRequest, url: String, info: File) = r.apply {
        if (UrlTools.isYouTube(url) && Regex("[?&/]ip[=/][0-9a-fA-F]+%3A").containsMatchIn(info.readText()) && newRoadWorks()) addOption("--force-ipv6")
    }

    /** @param quick without running the site's own code. The library always asks for that, and only a word after its own can take it back. */
    private fun request(url: String?, referer: String?, cookies: File?, patience: Int = 20, quick: Boolean = false) = YoutubeDLRequest(listOfNotNull("--no-js-runtimes".takeIf { quick }, url)).apply {
        if (quick && newRoadWorks()) addOption("--force-ipv6")
        addOption("--no-warnings"); addOption("--socket-timeout", patience); addOption("--extractor-retries", 5); addOption("--ignore-config")
        referer?.let { addOption("--referer", it) }
        cookies?.let { addOption("--cookies", it.path) }
    }

    /** Only when the person turned it on, and only this one site's cookies. */
    private fun <T> withCookies(url: String, block: (File?) -> T): T {
        val pairs = if (context.nira.settings.useSiteLogin) CookieManager.getInstance().getCookie(url) else null
        if (pairs.isNullOrBlank()) return block(null)
        val file = File.createTempFile("site", ".txt", context.noBackupFilesDir)
        try {
            val host = UrlTools.host(url).removePrefix("m.")
            file.writeText("# Netscape HTTP Cookie File\n" + pairs.split("; ").filter { '=' in it }.joinToString("") {
                ".$host\tTRUE\t/\tTRUE\t0\t${it.substringBefore('=')}\t${it.substringAfter('=')}\n"
            })
            return block(file)
        } finally {
            file.delete()
        }
    }
}
