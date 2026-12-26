package app.nira.browser.download

import org.json.JSONArray
import org.json.JSONObject

enum class Kind { VIDEO, AUDIO, FILE }
enum class JobState { QUEUED, RUNNING, PAUSED, DONE, FAILED }

data class Job(
    val id: String,
    val source: String,
    val title: String,
    val kind: Kind,
    val thumb: String? = null,
    /** Exact picture height to fetch; 0 = best there is. */
    val height: Int = 0,
    /** "m4a" keeps the original sound, "mp3" converts it. */
    val audio: String = "m4a",
    val referer: String? = null,
    val state: JobState = JobState.QUEUED,
    val done: Long = 0,
    val total: Long = 0,
    val speed: Long = 0,
    val finishing: Boolean = false,
    val uri: String? = null,
    val mime: String? = null,
    val error: String? = null,
    val at: Long = System.currentTimeMillis(),
    /** Subtitle languages to put into the video, as "th,en"; "auto:" in front when machine-made ones are fine. */
    val subs: String? = null,
) {
    val fraction get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
    val active get() = state == JobState.QUEUED || state == JobState.RUNNING
}

data class VideoChoice(val height: Int, val label: Int, val fps: Int, val bytes: Long)

/**
 * @param auto written by a machine, not by the video's maker.
 * @param here translated on this phone: sites list their own translations but seldom hand them out.
 */
data class Subtitle(val lang: String, val auto: Boolean, val here: Boolean = false)

data class MediaInfo(
    val source: String,
    val title: String,
    val by: String?,
    val thumb: String?,
    val seconds: Int,
    val videos: List<VideoChoice>,
    val hasAudio: Boolean,
    val audioBytes: Long,
    val live: Boolean,
    val referer: String? = null,
    val subs: List<Subtitle> = emptyList(),
    /** Every language there is, to choose another from. */
    val allSubs: List<Subtitle> = emptyList(),
    val spoken: String? = null,
)

/** Something to play right from its address. */
data class Sound(val title: String, val url: String, val headers: Map<String, String>, val readyAt: Long, val bytes: Long = 0)

/** One file of a video, to be fetched right from its address. [bytes] is 0 when the site doesn't say. */
data class Direct(val id: String, val ext: String, val url: String, val headers: Map<String, String>, val readyAt: Long, val bytes: Long)

/** Turns yt-dlp's long format table into the few choices a person cares about. */
object FormatPicker {
    fun parse(json: JSONObject, source: String, referer: String?, first: String = SubtitlePicker.FIRST): List<MediaInfo> {
        val entries = json.optJSONArray("entries") ?: return listOfNotNull(one(json, source, referer, first))
        return entries.objects().take(30).mapNotNull { one(it, it.str("webpage_url") ?: source, referer, first) }.distinctBy { it.source }
    }

    /** YouTube's fallback is one small file with picture and sound together. The real list has sound by itself. */
    fun complete(o: JSONObject) = o.optJSONArray("formats")?.objects().orEmpty().any { !it.hasVideo() && it.hasAudio() }

    private fun one(o: JSONObject, source: String, referer: String?, first: String): MediaInfo? {
        val formats = (o.optJSONArray("formats") ?: JSONArray().put(o)).objects().filterNot { it.optBoolean("has_drm") }
        val seconds = o.optDouble("duration", 0.0).let { if (it.isNaN()) 0 else it.toInt() }
        val audioOnly = formats.filter { !it.hasVideo() && it.hasAudio() }
        // Same preference as SOUND below, so the size shown is the size you get.
        val stereo = audioOnly.filter { it.optInt("audio_channels", 2) <= 2 }.ifEmpty { audioOnly }
        val audioBytes = stereo.filter { it.str("ext") == "m4a" }.ifEmpty { stereo }.lastOrNull()?.bytes(seconds) ?: 0
        val withVideo = formats.filter { it.hasVideo() }
        val videos = withVideo.groupBy { it.optInt("height", 0) }.map { (height, same) ->
            // yt-dlp lists worst to best and takes the last that fits.
            val best = same.lastOrNull { it.str("vcodec").orEmpty().startsWith("avc1") } ?: same.last()
            val size = best.bytes(seconds)
            VideoChoice(
                height = height,
                // A 1080×1920 clip is "1080p" to everyone, so name it by its short side.
                label = best.optInt("width", 0).let { w -> if (w in 1 until height) w else height },
                fps = same.maxOf { it.optDouble("fps", 0.0).orZero().toInt() },
                bytes = if (size == 0L) 0 else size + if (best.hasAudio()) 0 else audioBytes,
            )
        }.sortedByDescending { it.height }.let { all -> all.filter { it.height > 0 }.ifEmpty { all } }
        if (videos.isEmpty() && audioOnly.isEmpty()) return null
        return MediaInfo(
            source = source,
            title = o.str("title") ?: o.str("id") ?: "video",
            by = o.str("uploader") ?: o.str("channel"),
            thumb = o.str("thumbnail"),
            seconds = seconds,
            videos = videos,
            hasAudio = audioOnly.isNotEmpty() || withVideo.any { it.hasAudio() },
            audioBytes = audioBytes,
            live = o.optBoolean("is_live"),
            referer = referer,
            subs = SubtitlePicker.pick(o, first),
            allSubs = SubtitlePicker.all(o),
            spoken = o.str("language")?.substringBefore('-'),
        )
    }

    /** Stereo: surround tracks can outweigh the picture and phones play them no better. */
    private const val SOUND = "ba[ext=m4a][audio_channels<=?2]/ba[audio_channels<=?2]/ba"

    /** yt-dlp format rule for one job. H.264 first: every phone can play it. */
    fun selector(job: Job): String = when {
        job.kind == Kind.AUDIO -> "$SOUND/b"
        job.height <= 0 -> "bv*+($SOUND)/b"
        else -> job.height.let { h -> "bv*[height=$h][vcodec^=avc1]+($SOUND)/bv*[height=$h]+($SOUND)/b[height=$h]/bv*[height<=$h]+($SOUND)/b[height<=$h]/bv*+ba/b" }
    }

    /**
     * The files that [selector] would make yt-dlp take, when they can be fetched without it: picture and sound, or one with both.
     * @return null when yt-dlp has to do it
     */
    fun direct(o: JSONObject, job: Job): List<Direct>? {
        val all = o.optJSONArray("formats")?.objects().orEmpty().filterNot { it.optBoolean("has_drm") }
        // Worst to best.
        val alone = all.filter { !it.hasVideo() && it.hasAudio() }
        val stereo = alone.filter { it.optInt("audio_channels", 2) <= 2 }
        val sound = stereo.lastOrNull { it.str("ext") == "m4a" } ?: stereo.lastOrNull() ?: alone.lastOrNull()
        val picture = all.filter { it.hasVideo() && (job.height <= 0 || it.optInt("height") == job.height) }.let { l -> l.lastOrNull { job.height > 0 && it.str("vcodec").orEmpty().startsWith("avc1") } ?: l.lastOrNull() }
        val mine = when {
            job.kind == Kind.AUDIO -> listOf(sound ?: return null)
            picture == null -> return null
            picture.hasAudio() -> listOf(picture)
            else -> listOf(picture, sound ?: return null)
        }
        return mine.map { f ->
            val url = f.str("url")
            if (url == null || f.str("protocol") !in setOf("https", "http") || f.has("fragments") || f.str("cookies") != null) return null
            Direct(f.str("format_id")?.takeIf { Regex("[\\w.-]+").matches(it) } ?: return null, f.str("ext") ?: return null, url, f.headers(), f.optLong("available_at") * 1000, f.optLong("filesize"))
        }
    }

    /** The file with the smallest quality whose size is known: enough to see whether the addresses work. */
    fun sample(o: JSONObject): Direct? = o.optJSONArray("formats")?.objects().orEmpty().firstOrNull { it.optLong("filesize") > 0 && it.str("protocol") == "https" }
        ?.let { Direct("", "", it.getString("url"), it.headers(), 0, it.getLong("filesize")) }

    private fun JSONObject.headers() = optJSONObject("http_headers")?.let { h -> h.keys().asSequence().associateWith { h.getString(it) } }.orEmpty()

    /** The sound alone, in the language it was made in. YouTube may want the first call to wait a few seconds. */
    fun sound(o: JSONObject): Sound {
        val all = o.optJSONArray("formats")?.objects().orEmpty().filter { !it.optBoolean("has_drm") && !it.hasVideo() && it.hasAudio() && it.str("protocol") in setOf("https", "http") && it.optInt("audio_channels", 2) <= 2 }
        val own = all.maxOfOrNull { it.optInt("language_preference", -1) }
        val f = all.filter { it.optInt("language_preference", -1) == own }.let { l -> l.lastOrNull { it.str("ext") == "m4a" } ?: l.lastOrNull() } ?: error("no sound by itself")
        return Sound(o.str("title").orEmpty(), f.getString("url"), f.headers(), f.optLong("available_at") * 1000, f.optLong("filesize"))
    }

    private fun JSONObject.hasVideo(): Boolean = when (val c = str("vcodec")) {
        "none" -> false
        null -> optInt("height", 0) > 0 || (str("ext") in setOf("mp4", "webm", "mkv", "mov", "flv") && str("acodec") == null)
        else -> c.isNotEmpty()
    }

    private fun JSONObject.hasAudio(): Boolean = when (str("acodec")) {
        "none" -> false
        null -> str("vcodec") != "none" || str("ext") in setOf("mp3", "m4a", "ogg", "opus", "aac", "wav")
        else -> true
    }

    private fun JSONObject.bytes(seconds: Int): Long {
        val exact = optLong("filesize", 0).takeIf { it > 0 } ?: optLong("filesize_approx", 0)
        return if (exact > 0) exact else (optDouble("tbr", 0.0).orZero() * 125 * seconds).toLong()
    }

    private fun Double.orZero() = if (isNaN()) 0.0 else this
}

/** A video can come with a hundred languages. Take the few this person is likely to read. */
object SubtitlePicker {
    /** The language to get and to show whenever a video has it, whatever language the phone is in, until another is chosen in the settings. */
    const val FIRST = "th"
    private val NOT_TEXT = setOf("live_chat", "danmaku", "comments", "rechat")

    /** Everything a video has. A language written by its maker hides the machine's version of it. */
    fun all(o: JSONObject): List<Subtitle> {
        val made = languages(o, "subtitles")
        val machine = languages(o, "automatic_captions").filter { it !in made }.map { Subtitle(it, true) }
        return made.map { Subtitle(it, false) } + if (english(o) == null) machine else listOf(Subtitle(HERE, true, here = true)) + machine.filter { it.lang.base() != HERE }
    }

    /** What the phone can translate into. */
    const val HERE = "th"

    /** The English to make Thai subtitles from; null when there is none, or when there is real Thai. */
    fun english(o: JSONObject): String? {
        val made = languages(o, "subtitles")
        val machine = languages(o, "automatic_captions")
        val spoken = o.str("language")?.base()
        if (made.best(HERE) != null || spoken == HERE || "$HERE-orig" in machine) return null
        // A machine's English counts only when English was spoken; otherwise it is a translation too.
        return made.best("en") ?: machine.firstOrNull { it == "en-orig" } ?: if (spoken == "en") machine.best("en") else null
    }

    fun pick(o: JSONObject, first: String) = pick(all(o), o.str("language")?.base(), first)

    /** @param first the language to put in front; the original comes along in case a site refuses to hand out a translation. */
    fun pick(all: List<Subtitle>, spoken: String?, first: String): List<Subtitle> {
        val (byMachine, byMaker) = all.partition { it.auto }
        val made = byMaker.map { it.lang }
        val machine = byMachine.map { it.lang }
        val mine = listOfNotNull(first, "en", spoken).distinct().mapNotNull { made.best(it) }.distinct()
        // A language we can't guess is still better than nothing.
        val chosen = mine.ifEmpty { made.take(1) }.map { Subtitle(it, false) }
        val auto = when {
            chosen.any { it.lang.base() == first.base() } -> emptyList()
            // What was really said, then its translation, which sites often refuse to hand out.
            chosen.isEmpty() -> listOfNotNull(machine.firstOrNull { it.endsWith("-orig") } ?: spoken?.let { machine.best(it) }, machine.best(first))
            else -> listOfNotNull(machine.best(first))
        }
        // Other players show the first one in the file.
        return (chosen + auto.distinctBy { it.base() }.map { Subtitle(it, true) }).sortedBy { it.lang.base() != first.base() }.map { s -> if (s.auto && all.any { it.here && it.lang == s.lang }) s.copy(here = true) else s }
    }

    /** The language a job was asked to put first. */
    fun first(pack: String?) = pack?.removePrefix("auto:")?.substringBefore(',')?.base()

    /** What is left of [pack] after saving, in the same order. @param found the languages in the file, as "tha" or "th" */
    fun arrived(pack: String, found: List<String>): String? {
        fun String.long() = runCatching { java.util.Locale(base()).isO3Language }.getOrNull()?.ifEmpty { null } ?: base()
        val there = found.map { it.long() }.toSet()
        return pack.removePrefix("auto:").split(',').filter { it.long() in there }.ifEmpty { found }.joinToString(",").ifEmpty { null }
    }

    fun pack(subs: List<Subtitle>): String? = if (subs.isEmpty()) null else (if (subs.any { it.auto }) "auto:" else "") + subs.joinToString(",") { it.lang }

    private fun languages(o: JSONObject, key: String) = o.optJSONObject(key)?.let { all -> all.keys().asSequence().filter { it !in NOT_TEXT && (all.optJSONArray(it)?.length() ?: 0) > 0 }.toList() }.orEmpty()
    private fun List<String>.best(lang: String) = firstOrNull { it == lang } ?: firstOrNull { it.base() == lang.base() }
    private fun String.base() = substringBefore('-').substringBefore('_').lowercase()
}

fun JSONObject.str(key: String): String? = if (isNull(key)) null else optString(key).ifEmpty { null }
fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

/** One progress line, in the shape we ask yt-dlp to print it. */
data class Progress(val done: Long, val total: Long, val speed: Long) {
    companion object {
        const val TEMPLATE = "download:NIRA|%(progress.downloaded_bytes)s|%(progress.total_bytes)s|%(progress.total_bytes_estimate)s|%(progress.speed)s|%(info.ext)s"

        private val SUBTITLES = setOf("srt", "vtt", "ttml", "ass", "json3")

        fun parse(line: String): Progress? {
            val p = line.substringAfter("NIRA|", "").trim().split('|')
            // Subtitles are tiny and come first; they shouldn't show as a finished bar.
            if (p.size < 4 || p.getOrNull(4) in SUBTITLES) return null
            fun n(i: Int) = p[i].toDoubleOrNull()?.toLong() ?: 0
            return Progress(n(0), n(1).takeIf { it > 0 } ?: n(2), n(3))
        }
    }
}

enum class Trouble { OFFLINE, CHECK, LOGIN, PROTECTED, UNSUPPORTED, GONE, REGION, REFUSED, LIVE, APP_FILE, SPACE, OTHER;
    companion object {
        fun from(message: String?): Trouble {
            val m = message.orEmpty().lowercase()
            fun has(vararg s: String) = s.any { it in m }
            return when {
                has("app_file") -> APP_FILE
                has("no space left", "enospc") -> SPACE
                has("drm") -> PROTECTED
                has("not available in your country", "geo restrict", "geo-restrict", "blocked it in your country") -> REGION
                // The site wants to know who is asking, whatever the video. It passes; asking more makes it last longer.
                has("not a bot") -> CHECK
                has("sign in", "log in", "login", "private video", "members-only", "cookies", "age-restricted", "confirm your age") -> LOGIN
                has("unsupported url", "no video", "no media", "no formats", "unable to extract", "there is no") -> UNSUPPORTED
                has("video unavailable", "has been removed", "404", "not found", "does not exist", "no longer available") -> GONE
                has("live event will begin", "is live", "premieres in") -> LIVE
                has("403", "429", "forbidden", "too many requests") -> REFUSED
                has("resolve", "timed out", "timeout", "unreachable", "connection", "network", "unable to download", "ssl") -> OFFLINE
                else -> OTHER
            }
        }
    }
}

object FileNames {
    fun clean(name: String, fallback: String = "nira"): String {
        val safe = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().trimStart('.').trimEnd('.', ' ')
        // The file system counts bytes; Thai letters take three each.
        var out = safe
        while (out.toByteArray().size > 180) out = out.dropLast(1)
        return out.trim().ifEmpty { fallback }
    }

    fun mime(ext: String): String = when (ext.lowercase()) {
        "mp4", "m4v" -> "video/mp4"; "webm" -> "video/webm"; "mkv" -> "video/x-matroska"; "mov" -> "video/quicktime"; "3gp" -> "video/3gpp"
        "m4a" -> "audio/mp4"; "mp3" -> "audio/mpeg"; "opus", "ogg" -> "audio/ogg"; "flac" -> "audio/flac"; "wav" -> "audio/x-wav"; "aac" -> "audio/aac"
        "pdf" -> "application/pdf"; "zip" -> "application/zip"; "jpg", "jpeg" -> "image/jpeg"; "png" -> "image/png"; "webp" -> "image/webp"; "gif" -> "image/gif"
        else -> "application/octet-stream"
    }
}
