package app.nira.browser

import app.nira.browser.download.SubtitleText
import app.nira.browser.download.Cue
import app.nira.browser.download.FileNames
import app.nira.browser.download.FormatPicker
import app.nira.browser.download.PageInfo
import app.nira.browser.download.Job
import app.nira.browser.download.Kind
import app.nira.browser.download.Pieces
import app.nira.browser.download.Progress
import app.nira.browser.download.SubtitlePicker
import app.nira.browser.download.Trouble
import app.nira.browser.update.Release
import app.nira.browser.web.Leave
import app.nira.browser.web.LeaveRules
import app.nira.browser.web.MediaFinder
import app.nira.browser.web.RequestKind
import app.nira.browser.web.UrlTools
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    private val s = "https://s.example/?q=%s"

    @Test fun typedTextBecomesAddressOrSearch() {
        mapOf(
            "example.com" to "https://example.com", "example.com/a?b=c" to "https://example.com/a?b=c", "http://a.b/c" to "http://a.b/c",
            "localhost:8080/x" to "https://localhost:8080/x", "192.168.1.1" to "https://192.168.1.1", "example.com:8443" to "https://example.com:8443",
            "ไทย.com" to "https://ไทย.com", "hello" to "https://s.example/?q=hello", "what is 3.5" to "https://s.example/?q=what+is+3.5",
            "แมว น่ารัก" to "https://s.example/?q=%E0%B9%81%E0%B8%A1%E0%B8%A7+%E0%B8%99%E0%B9%88%E0%B8%B2%E0%B8%A3%E0%B8%B1%E0%B8%81",
            "javascript:alert(1)" to "https://s.example/?q=javascript%3Aalert%281%29", "file:///etc/hosts" to "https://s.example/?q=file%3A%2F%2F%2Fetc%2Fhosts",
        ).forEach { (typed, want) -> assertEquals(typed, want, UrlTools.fromInput(typed, s)) }
    }

    @Test fun hostIsNotFooled() {
        assertEquals("evil.com", UrlTools.host("https://youtube.com@evil.com/watch"))
        assertEquals("example.com", UrlTools.host("https://WWW.Example.com:443/a"))
        assertEquals("[::1]", UrlTools.host("http://[::1]:80/"))
        assertEquals("", UrlTools.host("about:blank"))
    }

    @Test fun upgradesToHttpsExceptAtHome() {
        assertEquals("https://example.com/a", UrlTools.upgrade("http://example.com/a"))
        assertEquals("http://192.168.1.1/", UrlTools.upgrade("http://192.168.1.1/"))
        assertEquals("http://10.0.2.2:8080/", UrlTools.upgrade("http://10.0.2.2:8080/"))
        assertEquals("https://192.168.1.1.evil.com/", UrlTools.upgrade("http://192.168.1.1.evil.com/"))
    }

    @Test fun findsLinkInSharedText() {
        assertEquals("https://youtu.be/abc?si=1", UrlTools.firstLink("ดูนี่! https://youtu.be/abc?si=1. เยี่ยม"))
        assertNull(UrlTools.firstLink("no link"))
    }

    @Test fun pagesCannotLeaveOrInstallOnTheirOwn() {
        val store = "intent://details?id=x#Intent;scheme=market;package=com.android.vending;end"
        for (u in listOf("market://details?id=x", store, "tel:123", "whatsapp://send", "https://play.google.com/store/apps/details?id=x"))
            assertEquals(u, Leave.Ignore, LeaveRules.decide(u, tapped = false))
        assertEquals(Leave.InstallPage("market://details?id=x"), LeaveRules.decide("market://details?id=x", true))
        assertEquals(Leave.InstallPage(store), LeaveRules.decide(store, true))
        assertEquals(Leave.OpenApp("tel:123"), LeaveRules.decide("tel:123", true))
        for (u in listOf("javascript:x", "file:///sdcard/a", "content://a/b", "data:text/html,x")) assertEquals(Leave.Ignore, LeaveRules.decide(u, true))
        assertEquals(Leave.Web("https://a.b/c"), LeaveRules.decide("intent://x#Intent;scheme=foo;S.browser_fallback_url=https%3A%2F%2Fa.b%2Fc;end", true))
        // A store address hidden in the fallback is still a store.
        val sneaky = "intent://x#Intent;scheme=foo;S.browser_fallback_url=https%3A%2F%2Fplay.google.com%2Fstore;end"
        assertEquals(Leave.InstallPage(sneaky), LeaveRules.decide(sneaky, true))
    }

    @Test fun recognisesAppFiles() {
        assertTrue(LeaveRules.isAppFile("https://a.b/x.APK?t=1", null, null))
        assertTrue(LeaveRules.isAppFile("https://a.b/get", "application/vnd.android.package-archive", null))
        assertTrue(LeaveRules.isAppFile("https://a.b/get", "application/octet-stream", "video.mp4.apk"))
        assertFalse(LeaveRules.isAppFile("https://a.b/x.pdf", "application/pdf", "x.pdf"))
    }

    @Test fun recognisesVideo() {
        for (u in listOf("https://www.youtube.com/watch?v=abc", "https://m.youtube.com/shorts/abc", "https://youtu.be/abcdefg", "https://www.tiktok.com/@a/video/123", "https://x.com/a/status/12",
            "https://www.instagram.com/reel/Abc_1/", "https://vimeo.com/22439234", "https://archive.org/details/x")) assertTrue(u, MediaFinder.isVideoPage(u))
        for (u in listOf("https://www.youtube.com/", "https://evil.com/youtube.com/watch?v=1", "https://notyoutube.com/watch?v=1", "")) assertFalse(u, MediaFinder.isVideoPage(u))
        assertEquals("m3u8", MediaFinder.match("https://a.b/live/master.m3u8?x=1", "https://a.b/")?.kind)
        assertNull(MediaFinder.match("https://a.b/seg-12.mp4", "https://a.b/"))
        assertNull(MediaFinder.match("https://a.b/app.js", "https://a.b/"))
        assertNull(MediaFinder.match("blob:https://a.b/1.mp4", "https://a.b/"))
    }

    @Test fun guessesRequestKind() {
        assertEquals(listOf("script"), RequestKind.guess("https://a.b/x.js?v=1", "*/*", false))
        assertEquals(listOf("image"), RequestKind.guess("https://a.b/x", "image/avif,image/webp,*/*", false))
        assertEquals(listOf("subdocument"), RequestKind.guess("https://a.b/x", "text/html,*/*", false))
        assertEquals(listOf("document"), RequestKind.guess("https://a.b/x", "text/html", true))
    }

    private val sample = """{"title":"คลิป","duration":100,"webpage_url":"https://a.b/v","thumbnail":null,"formats":[
        {"format_id":"sb","ext":"mhtml","vcodec":"none","acodec":"none","height":90},
        {"format_id":"6ch","ext":"m4a","vcodec":"none","acodec":"mp4a.40.2","audio_channels":6,"filesize":99000},
        {"format_id":"a","ext":"m4a","vcodec":"none","acodec":"mp4a.40.2","filesize":1000},
        {"format_id":"v1","ext":"mp4","vcodec":"avc1.64","acodec":"none","height":1080,"width":1920,"fps":60,"filesize":9000},
        {"format_id":"v2","ext":"webm","vcodec":"vp9","acodec":"none","height":1080,"width":1920,"fps":60,"filesize":7000},
        {"format_id":"v3","ext":"webm","vcodec":"vp9","acodec":"none","height":2160,"width":3840,"fps":30,"filesize_approx":50000},
        {"format_id":"d","ext":"mp4","vcodec":"avc1","acodec":"none","height":4320,"has_drm":true},
        {"format_id":"c","ext":"mp4","vcodec":"avc1","acodec":"mp4a","height":360,"width":640,"tbr":800}]}"""

    @Test fun offersOneChoicePerQuality() {
        val m = FormatPicker.parse(JSONObject(sample), "https://a.b/v", null).single()
        assertEquals("คลิป", m.title)
        assertNull(m.thumb)
        assertEquals(listOf(2160, 1080, 360), m.videos.map { it.label })
        assertEquals(10000, m.videos[1].bytes)          // H.264 picture plus sound
        assertEquals(800L * 125 * 100, m.videos[2].bytes) // sound already inside
        assertTrue(m.hasAudio)
    }

    @Test fun tallClipIsNamedByItsShortSide() {
        val o = JSONObject("""{"title":"t","formats":[{"ext":"mp4","vcodec":"h264","acodec":"aac","width":1080,"height":1920}]}""")
        assertEquals(1080, FormatPicker.parse(o, "https://a.b", null).single().videos.single().label)
    }

    @Test fun plainFileWithoutDetailsStillWorks() {
        val o = JSONObject("""{"title":"t","ext":"mp4","url":"https://a.b/x.mp4"}""")
        assertEquals(listOf(0), FormatPicker.parse(o, "https://a.b/x.mp4", null).single().videos.map { it.height })
    }

    @Test fun protectedVideoOffersNothing() =
        assertTrue(FormatPicker.parse(JSONObject("""{"title":"t","formats":[{"ext":"mp4","vcodec":"avc1","height":720,"has_drm":true}]}"""), "https://a.b", null).isEmpty())

    @Test fun choosesExactHeightFirst() {
        val f = FormatPicker.selector(Job("1", "u", "t", Kind.VIDEO, height = 2160))
        assertTrue(f, f.startsWith("bv*[height=2160]"))
        assertTrue(FormatPicker.selector(Job("1", "u", "t", Kind.AUDIO)).startsWith("ba"))
    }

    @Test fun readsProgress() {
        assertEquals(Progress(512, 2048, 100), Progress.parse("NIRA|512|NA|2048.5|100.7"))
        assertEquals(Progress(5, 10, 0), Progress.parse("NIRA|5|10|NA|NA"))
        assertNull(Progress.parse("[download] 10%"))
        assertNull("subtitles don't count", Progress.parse("NIRA|900|900|NA|100|srt"))
        assertEquals(Progress(9, 90, 1), Progress.parse("NIRA|9|90|NA|1|mp4"))
    }

    @Test fun offersOnlyNewerVersionsThatFit() {
        val json = JSONObject("""{"versionCode":3,"versionName":"1.2.0","minSdk":34,"notes":"x","apk":{"arm64-v8a":{"url":"https://a/64","sha256":"AB","size":5},"armeabi-v7a":{"url":"https://a/32","sha256":"cd"}}}""")
        fun find(have: Long, android: Int, vararg abis: String) = Release.parse(json, have, abis.toList(), android)
        assertEquals(Release(3, "1.2.0", "x", "https://a/64", "ab", 5), find(2, 34, "arm64-v8a", "armeabi-v7a"))
        assertEquals("https://a/32", find(2, 35, "armeabi-v7a")?.url)
        assertNull("same version", find(3, 34, "arm64-v8a"))
        assertNull("phone too old", find(2, 33, "arm64-v8a"))
        assertNull("no file for this phone", find(2, 34, "x86_64"))
    }

    @Test fun picksSubtitlesWorthHaving() {
        fun o(made: String, machine: String = "", spoken: String? = null) = JSONObject().put("language", spoken)
            .put("subtitles", JSONObject().apply { made.split(' ').filter { it.isNotEmpty() }.forEach { put(it, org.json.JSONArray("[{}]")) } })
            .put("automatic_captions", JSONObject().apply { machine.split(' ').filter { it.isNotEmpty() }.forEach { put(it, org.json.JSONArray("[{}]")) } })
        fun pick(o: JSONObject) = SubtitlePicker.pack(SubtitlePicker.pick(o, "th"))
        assertEquals("th,en-GB", pick(o("de en-GB fr th live_chat")))
        assertEquals("th,ja", pick(o("de ja th", "en th", "ja")))
        assertEquals("the maker's English, a machine's Thai", "auto:th,en", pick(o("en de", "en th de")))
        assertEquals("auto:th,en-orig", pick(o("", "de en en-orig th", "en")))
        assertEquals("auto:th-orig", pick(o("", "de en th th-orig", "th")))
        assertEquals("English alone: Thai is made here", "auto:th,en", pick(o("en")))
        assertEquals("de", pick(o("de fr")))
        assertEquals("en", SubtitlePicker.english(o("en de", "th en-orig")))
        assertEquals("en-orig", SubtitlePicker.english(o("", "th en en-orig", "en")))
        assertNull("that English is a translation itself", SubtitlePicker.english(o("", "th en ko-orig", "ko")))
        assertNull(SubtitlePicker.english(o("th en")))
        assertNull(SubtitlePicker.english(o("en", "th-orig", "th")))
        assertTrue(SubtitlePicker.pick(o("en", "th"), "th").first().here)
        assertNull(pick(o("live_chat")))
        assertNull(pick(JSONObject()))
        // Another language, chosen for one video.
        fun other(o: JSONObject, lang: String) = SubtitlePicker.pack(SubtitlePicker.pick(SubtitlePicker.all(o), o.optString("language").ifEmpty { null }, lang))
        assertEquals("en,th", other(o("en th", "", "th"), "en"))
        assertEquals("auto:ko,en", other(o("en", "th ko"), "ko"))
        assertEquals("zh-Hans", other(o("th zh-Hans zh-Hant"), "zh-Hans"))
        assertEquals("ko", SubtitlePicker.first("auto:ko,en"))
        assertEquals("th", SubtitlePicker.first("th-orig"))
        assertNull(SubtitlePicker.first(null))
        assertEquals("th,en", SubtitlePicker.arrived("auto:th,en", listOf("eng", "tha")))
        assertEquals("en", SubtitlePicker.arrived("auto:th,en", listOf("eng")))
        assertEquals("pt-BR", SubtitlePicker.arrived("pt-BR,en", listOf("por")))
        assertNull(SubtitlePicker.arrived("auto:th", emptyList()))
    }

    @Test fun translatesWholeSentencesInTime() {
        val srt = "1\n00:00:01,000 --> 00:00:03,000\n<i>So in</i>\n\n2\n00:00:02,000 --> 00:00:04,000\ncollege I met Dr. Lee. Hello\nthere!\n\n3\n00:00:09,000 --> 00:00:10,000\n[Music]\n\n4\n00:01:00,000 --> 00:01:12,000\nLong.\n"
        val cues = SubtitleText.parse(srt)
        assertEquals(listOf("So in", "college I met Dr. Lee. Hello there!", "[Music]", "Long."), cues.map { it.text })
        val s = SubtitleText.sentences(cues)
        assertEquals(listOf("So in college I met Dr. Lee.", "Hello there!", "[Music]", "Long."), s.map { it.text })
        assertEquals(1000L, s[0].from); assertTrue("${s[0]}", s[0].to in 3000..3600); assertEquals(4000L, s[1].to)
        val thai = SubtitleText.toThai(cues) { l -> l.map { if (it == "Long.") "ทําให้ดู ".repeat(20) else if (it.startsWith("Hello")) "" else "ไทย" } }
        assertEquals(listOf("ไทย", "Hello there!", "[ดนตรี]"), thai.take(3).map { it.text })
        val long = thai.drop(3)
        assertTrue("$long", long.size in 2..4 && long.all { it.text.length <= 90 && it.text.startsWith("ทำ") })
        assertEquals(60_000L, long.first().from); assertEquals(72_000L, long.last().to)
        assertTrue(long.zipWithNext().all { (a, b) -> a.to == b.from })
        assertEquals(thai, SubtitleText.parse(SubtitleText.write(thai)))
        // Machine-made, without a single full stop.
        val flat = SubtitleText.sentences((0 until 40).map { Cue(it * 2000L, it * 2000L + 3000, "words that just go on and on") })
        assertTrue("${flat.size}", flat.size in 10..20 && flat.all { it.text.length < 130 })
    }

    @Test fun explainsFailures() {
        mapOf(
            "ERROR: This video is DRM protected" to Trouble.PROTECTED, "Sign in to confirm you’re not a bot" to Trouble.CHECK, "Sign in to confirm your age" to Trouble.LOGIN, "Private video. Sign in if you've been granted access" to Trouble.LOGIN, "ERROR: Unsupported URL: x" to Trouble.UNSUPPORTED,
            "HTTP Error 403: Forbidden" to Trouble.REFUSED, "Failed to resolve 'x'" to Trouble.OFFLINE, "Video unavailable" to Trouble.GONE, null to Trouble.OTHER,
        ).forEach { (m, want) -> assertEquals(m, want, Trouble.from(m)) }
    }

    @Test fun mobileDataUpdatesLessOften() {
        val hour = 3_600_000L; val now = 1_000_000 * hour
        fun due(hours: Int, metered: Boolean) = app.nira.browser.update.UpdateJob.due(now, now - hours * hour, 2, metered)
        assertTrue(due(48, false)); assertFalse(due(24, false))
        assertFalse(due(72, true)); assertTrue(due(144, true))
        assertTrue("never yet", app.nira.browser.update.UpdateJob.due(now, 0, 3, true))
    }

    @Test fun fileNamesAreSafe() {
        assertEquals("a b c", FileNames.clean("a/b:c"))
        assertEquals("nira", FileNames.clean("..."))
        assertEquals("etc passwd", FileNames.clean("../etc/passwd").trimStart('.', ' '))
        assertTrue(FileNames.clean("ก".repeat(300)).toByteArray().size <= 180)
        assertNotNull(FileNames.clean("😀".repeat(100)))
    }

    @Test fun quickLookOnlyForYouTubeAndOnlyWhenComplete() {
        for (u in listOf("https://m.youtube.com/watch?v=x", "https://www.youtube.com/shorts/x", "https://youtu.be/x")) assertTrue(u, UrlTools.isYouTube(u))
        for (u in listOf("https://notyoutube.com/", "https://youtube.com.evil.com/", "https://example.com/youtube.com")) assertFalse(u, UrlTools.isYouTube(u))
        val both = """{"vcodec":"avc1","acodec":"mp4a","height":360}"""
        assertFalse(FormatPicker.complete(JSONObject("""{"formats":[$both]}""")))
        assertTrue(FormatPicker.complete(JSONObject("""{"formats":[$both,{"vcodec":"none","acodec":"opus"}]}""")))
    }

    @Test fun readsAVideoFromItsOwnPage() {
        assertEquals("gJbIM-HygLI", PageInfo.videoId("https://m.youtube.com/watch?v=gJbIM-HygLI&list=RDgJbIM-HygLI"))
        assertEquals("gJbIM-HygLI", PageInfo.videoId("https://www.youtube.com/shorts/gJbIM-HygLI?x=1"))
        assertEquals(null, PageInfo.videoId("https://a.b/watch?v=gJbIM-HygLI"))
        assertEquals(null, PageInfo.videoId("https://m.youtube.com/"))
        fun page(status: String = "OK", live: Boolean = false, sound: Boolean = true) = """{"status":"$status","video":{"title":"t","author":"a","lengthSeconds":"192","isLive":$live,"thumbnail":{"thumbnails":[{"url":"small","width":1},{"url":"big","width":9}]}},
            "formats":[{"mimeType":"video/webm; codecs=\"vp9\"","width":1920,"height":1080,"fps":30,"contentLength":"900","bitrate":3000000},{"mimeType":"video/mp4; codecs=\"avc1.64\"","width":1920,"height":1080,"fps":30,"contentLength":"1000","bitrate":2500000}
            ${if (sound) """,{"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","contentLength":"100","bitrate":130000,"audioChannels":2},{"mimeType":"audio/mp4; codecs=\"mp4a.40.5\"","contentLength":"40","bitrate":50000,"audioChannels":2}""" else ""}],
            "captions":{"captionTracks":[{"languageCode":"en","kind":"asr"}],"translationLanguages":[{"languageCode":"th"},{"languageCode":"fr"}]}}"""
        val m = PageInfo.read(page(), "https://m.youtube.com/watch?v=x", "th")!!
        assertEquals(listOf("t", "a", "big", 192, 1100L, 100L), listOf(m.title, m.by, m.thumb, m.seconds, m.videos.single().bytes, m.audioBytes))
        assertEquals("th", m.subs.first().lang); assertTrue(m.subs.first().here)
        // Not enough to go by: the site is asked, as before.
        listOf(page("LOGIN_REQUIRED"), page(live = true), page(sound = false), "null", null).forEach { assertEquals(null, PageInfo.read(it, "https://m.youtube.com/watch?v=x", "th")) }
    }

    @Test fun soundAloneForTheNextSong() {
        fun f(id: String, more: String) = """{"url":"http://x/$id","vcodec":"none","acodec":"mp4a","protocol":"https"$more}"""
        val o = org.json.JSONObject("""{"title":"T","formats":[${f("opus", ",\"ext\":\"webm\"")},${f("own", ",\"ext\":\"m4a\",\"language_preference\":10,\"available_at\":5,\"filesize\":7,\"http_headers\":{\"A\":\"b\"}")},
            ${f("dubbed", ",\"ext\":\"m4a\"")},${f("surround", ",\"ext\":\"m4a\",\"language_preference\":10,\"audio_channels\":6")},{"url":"http://x/v","vcodec":"avc1","acodec":"none","protocol":"https"},${f("stream", ",\"ext\":\"m4a\",\"language_preference\":10").replace("\"https\"", "\"m3u8_native\"")}]}""")
        assertEquals(app.nira.browser.download.Sound("T", "http://x/own", mapOf("A" to "b"), 5000, 7), FormatPicker.sound(o))
        assertThrows(IllegalStateException::class.java) { FormatPicker.sound(org.json.JSONObject("{}")) }
    }

    @Test fun signInPageIsNoBlockList() {
        fun list(text: String) = java.io.File.createTempFile("list", ".txt").run { writeText(text); app.nira.browser.shields.Shields.isList(this).also { delete() } }
        assertTrue(list("! Title: Nira\n||ads.example^")); assertTrue(list("[Adblock Plus 2.0]\n! x"))
        assertFalse(list("\n  <!DOCTYPE html><title>Wi-Fi</title>")); assertFalse(list(""))
    }

    @Test fun songsInsideALongVideo() {
        fun read(marks: String, text: String) = app.nira.browser.download.Parts.read(org.json.JSONObject().put("marks", org.json.JSONArray(marks)).put("text", text)).map { Triple(it.title, it.from, it.to) }
        assertEquals("YouTube's own list, which comes twice", listOf(Triple("A", 0, 200), Triple("B", 200, null)),
            read("""[{"at":0,"title":"A"},{"at":200,"title":"B"},{"at":0,"title":"A"},{"at":200,"title":"B"}]""", "0:00 x\n1:00 y\n2:00 z"))
        assertEquals("the description", listOf(Triple("1. เพลงแรก", 0, 225), Triple("เพลงสอง", 225, 3725), Triple("", 3725, null)),
            read("[]", "รวมเพลง 2026\n00:00 1. เพลงแรก\n[03:45 - 07:10] เพลงสอง\n0:30 ย้อนกลับ\n1:02:05\nhttps://example.com"))
        assertEquals("written for a longer video", emptyList<Any>(), app.nira.browser.download.Parts.read(org.json.JSONObject().put("long", 47.9).put("text", "0:00 a\n3:53 b\n8:37 c")))
        assertEquals("one time is no list", emptyList<Any>(), read("[]", "Live at 19:30 tonight"))
    }

    // ---------- Over several connections ----------

    /** A site that gives parts of [data], and refuses everything after [limit] calls at a time. */
    private fun <T> parts(data: ByteArray, limit: Int = 99, broken: (Int) -> Boolean = { false }, late: (Int) -> Boolean = { false }, block: (String, java.util.concurrent.ConcurrentLinkedQueue<String>) -> T): T {
        val asked = java.util.concurrent.ConcurrentLinkedQueue<String>(); val busy = java.util.concurrent.atomic.AtomicInteger(); val calls = java.util.concurrent.atomic.AtomicInteger()
        val server = java.net.ServerSocket(0)
        fun serve(x: java.net.Socket) {
            val lines = x.getInputStream().bufferedReader().let { r -> generateSequence { r.readLine()?.ifEmpty { null } }.toList() }
            val (a, b) = lines.first { it.startsWith("Range:") }.substringAfter("bytes=").trim().split('-'); val from = a.toInt(); val to = b.toIntOrNull() ?: (data.size - 1)
            asked += "$from-$to"; val n = calls.incrementAndGet(); val out = x.getOutputStream()
            try {
                if (busy.incrementAndGet() > limit || late(n) && run { Thread.sleep(700); true }) out.write("HTTP/1.1 429 No\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()) else {
                    out.write("HTTP/1.1 206 OK\r\nContent-Range: bytes $from-$to/${data.size}\r\nContent-Length: ${to - from + 1}\r\nConnection: close\r\n\r\n".toByteArray())
                    var i = from; val end = if (broken(n)) from + 300_000 else to + 1
                    while (i < minOf(end, to + 1)) { val m = minOf(100_000, to + 1 - i); out.write(data, i, m); out.flush(); i += m; Thread.sleep(4) }
                }
            } finally { busy.decrementAndGet() }
        }
        kotlin.concurrent.thread(isDaemon = true) { while (!server.isClosed) runCatching { val x = server.accept(); kotlin.concurrent.thread(isDaemon = true) { runCatching { x.use(::serve) } } } }
        try { return block("http://127.0.0.1:${server.localPort}/f", asked) } finally { server.close() }
    }

    private fun ask(url: String, from: Long, to: Long?) = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply { setRequestProperty("Range", "bytes=$from-${to?.minus(1) ?: ""}") }

    private fun fetched(url: String, size: Int, count: Int, span: Long = Long.MAX_VALUE, dir: java.io.File = kotlin.io.path.createTempDirectory().toFile(), wanted: () -> Boolean = { true }): ByteArray {
        val file = java.io.File(dir, "f")
        Pieces(file, java.io.File(dir, "l"), size.toLong(), "v", span) { a, b -> ask(url, a, b) }.fetch(count, ask(url, 0, span.takeIf { it < size }), wanted) {}
        return file.readBytes()
    }

    private val data = ByteArray(9_300_000) { (it * 31 + it / 977).toByte() }

    @Test fun piecesMakeTheWholeFile() {
        for (count in listOf(1, 3, 16)) for (span in listOf(Long.MAX_VALUE, 3_000_000L)) parts(data) { url, asked ->
            assertTrue("$count $span", data.contentEquals(fetched(url, data.size, count, span)))
            assertTrue("$asked", asked.all { r -> r.split('-').let { (a, b) -> b.toLong() - a.toLong() < span } })
        }
    }

    @Test fun piecesWithFewerConnectionsThanWanted() = parts(data, limit = 2) { url, _ -> assertTrue(data.contentEquals(fetched(url, data.size, 8))) }

    @Test fun piecesWithOneTurnedAwayLate() = parts(data, late = { it == 2 }) { url, _ -> assertTrue(data.contentEquals(fetched(url, data.size, 4))) }

    @Test fun piecesSurviveDroppedConnections() = parts(data, broken = { it % 5 == 2 }) { url, _ -> assertTrue(data.contentEquals(fetched(url, data.size, 4))) }

    @Test fun piecesGoOnAfterABreak() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        parts(data) { url, asked ->
            val end = System.nanoTime() + 150_000_000
            assertTrue(runCatching { fetched(url, data.size, 4, dir = dir, wanted = { java.io.File(dir, "l").readLines().size < 4 && System.nanoTime() < end + 5_000_000_000 }) }.isFailure)
            val there = java.io.File(dir, "l").readLines().drop(1).size
            assertTrue("$there", there >= 3); asked.clear()
            assertTrue(data.contentEquals(fetched(url, data.size, 4, dir = dir)))
        }
    }

    @Test fun takesTheSameFilesAsTheTool() {
        fun f(id: String, h: Int?, v: String, a: String, ext: String, more: String = "") = """{"format_id":"$id","height":${h ?: "null"},"vcodec":"$v","acodec":"$a","ext":"$ext","protocol":"https","url":"https://x.test/$id","filesize":5$more}"""
        val all = listOf(f("139", null, "none", "mp4a", "m4a"), f("251", null, "none", "opus", "webm"), f("140", null, "none", "mp4a", "m4a"), f("6ch", null, "none", "mp4a", "m4a", ""","audio_channels":6"""),
            f("18", 360, "avc1.4", "mp4a", "mp4"), f("243", 360, "vp9", "none", "webm"), f("137", 1080, "avc1.6", "none", "mp4"), f("248", 1080, "vp9", "none", "webm"), f("313", 2160, "vp9", "none", "webm"))
        fun pick(kind: Kind, h: Int, l: List<String> = all) = FormatPicker.direct(JSONObject("""{"formats":[${l.joinToString()}]}"""), Job("1", "s", "t", kind, height = h))?.map { it.id }
        assertEquals(listOf("137", "140"), pick(Kind.VIDEO, 1080))
        assertEquals(listOf("313", "140"), pick(Kind.VIDEO, 2160))
        assertEquals(listOf("18"), pick(Kind.VIDEO, 360))
        assertEquals(listOf("140"), pick(Kind.AUDIO, 0))
        assertNull(pick(Kind.VIDEO, 720))
        assertNull("a stream", pick(Kind.VIDEO, 0, listOf(f("1", 720, "avc1", "mp4a", "mp4").replace("\"https\"", "\"m3u8_native\""))))
    }
}
