package app.nira.browser

import app.nira.browser.ui.language
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onAllNodesWithTag
import android.content.ComponentName
import android.content.Intent
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.nira.browser.data.Playlists
import app.nira.browser.data.Repeat
import app.nira.browser.data.WhenOver
import app.nira.browser.download.Part
import app.nira.browser.ui.Sheet
import android.media.AudioManager
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import app.nira.browser.download.PageInfo
import app.nira.browser.download.Job
import app.nira.browser.download.JobState
import app.nira.browser.download.Kind
import app.nira.browser.download.SubtitlePicker
import app.nira.browser.play.PagePlayService
import app.nira.browser.play.PlaybackService
import app.nira.browser.shields.Helpers
import app.nira.browser.ui.Lookup
import app.nira.browser.ui.Place
import app.nira.browser.ui.Question
import app.nira.browser.update.AppUpdate
import app.nira.browser.web.Tab
import org.json.JSONTokener
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class PhoneTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val site = Site()
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.nira
    private val state get() = rule.activity.state
    private val tab: Tab get() = state.browser.current

    @Before fun setUp() {
        device.executeShellCommand("pm grant ${app.packageName} android.permission.POST_NOTIFICATIONS")
        app.settings.shieldsOn = true
        until("shields") { app.shields.ready }
        ui { state.browser.closeAll(); state.browse() }
    }

    @After fun tearDown() { app.downloads.jobs.value.forEach { app.downloads.remove(it.id, true) }; app.playlists.all.value.forEach { app.playlists.delete(it.id) }; app.settings.repeat = Repeat.ALL; app.settings.whenOver = WhenOver.SUGGESTED; site.close() }

    private fun <T> ui(f: () -> T): T = rule.runOnUiThread(f)

    private fun until(what: String, seconds: Int = 30, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000
        while (!ui(ok)) { if (System.currentTimeMillis() > end) throw AssertionError("waited for: $what; jobs=${app.downloads.jobs.value}; asked=${site.asked}"); Thread.sleep(100) }
    }

    private fun open(path: String, html: String? = null, root: String = site.root) {
        html?.let { site.pages[path] = "<!doctype html><meta name=viewport content='width=device-width'><title>T</title>$it" }
        ui { state.open(root + path) }
        until("page $path") { tab.url == root + path && tab.title.isNotEmpty() && tab.progress == 1f }
    }

    private fun js(code: String, on: Tab = tab): Any? {
        val answer = CompletableFuture<String>()
        ui { on.web!!.evaluateJavascript(code) { answer.complete(it) } }
        return JSONTokener(answer.get(10, TimeUnit.SECONDS)).nextValue()
    }

    private fun tapPage() { rule.waitForIdle(); device.click(device.displayWidth / 2, device.displayHeight / 2) }
    private val everywhere = "style='position:fixed;top:0;left:0;right:0;bottom:0;background:#9cf'"

    // ---------- Browsing ----------

    @Test fun typesAnAddressAndOpensIt() {
        site.pages["/hello"] = "<title>Hello</title><h1>Hello</h1>"
        rule.onNodeWithTag("search").performClick()
        rule.onNodeWithTag("addressField").performTextReplacement(site.root + "/hello")
        rule.onNodeWithTag("addressField").performImeAction()
        until("title") { tab.title == "Hello" }
        rule.onNodeWithTag("address").assertIsDisplayed()
        until("history") { app.db.history(5).any { it.url.endsWith("/hello") } }
    }

    @Test fun backGoesThroughPagesThenHome() {
        open("/one", "1"); open("/two", "2")
        until("can go back") { tab.canBack }
        rule.waitForIdle()
        ui { rule.activity.onBackPressedDispatcher.onBackPressed() }
        until("first page") { tab.url.endsWith("/one") && !tab.canBack }
        rule.waitForIdle()
        ui { rule.activity.onBackPressedDispatcher.onBackPressed() }
        until("home") { tab.isHome }
        rule.onNodeWithTag("search").assertIsDisplayed()
    }

    @Test fun tabsSurviveBeingRecreated() {
        open("/keep", "keep")
        rule.activityRule.scenario.recreate()
        until("same page") { tab.url.endsWith("/keep") }
        until("page loaded again") { tab.web != null && tab.progress == 1f }
    }

    @Test fun otherTabsGiveTheirMemoryBack() {
        open("/one", "one")
        val first = tab
        ui { state.browser.add("${site.root}/one", after = first) }
        until("second tab") { tab !== first && tab.web != null && tab.progress == 1f }
        ui { rule.activity.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) }
        assertNull(first.web); assertNotNull(tab.web)
        ui { state.browser.select(first) }
        until("first tab is back") { first.web?.progress == 100 && first.url.endsWith("/one") }
    }

    @Test fun explainsWhenNothingAnswers() {
        ui { state.open("http://127.0.0.1:1/") }
        until("problem") { tab.problem != null }
        rule.onNodeWithText(rule.activity.getString(R.string.retry)).assertIsDisplayed()
    }

    // ---------- Protection ----------

    private val adPage = "<div class='adsbygoogle-wrapper' id=ad style='height:50px'>AD</div><p id=ok>text</p>" +
        "<script>r={};function t(n,u){fetch(u,{mode:'no-cors'}).then(x=>r[n]=x.type,()=>r[n]='failed')}t('own','/clip.mp4')</script>" +
        "<script src='https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js'></script><img src='https://securepubads.g.doubleclick.net/x.gif'>"

    @Test fun blocksAdsAndHidesTheirSpace() {
        // The lists leave plain "localhost" and 127.0.0.1 alone, so pretend to be a named site.
        app.settings.httpsFirst = false
        try { open("/ads", adPage, site.root.replace("127.0.0.1", "news.localhost")) } finally { app.settings.httpsFirst = true }
        until("blocked") { tab.blocked >= 2 }
        assertTrue(tab.blockedHosts.toString(), tab.blockedHosts.any { "googlesyndication" in it })
        val end = System.currentTimeMillis() + 10_000
        while (js("getComputedStyle(document.getElementById('ad')).display") != "none" && System.currentTimeMillis() < end) Thread.sleep(200)
        assertEquals("none", js("getComputedStyle(document.getElementById('ad')).display"))
        assertEquals("block", js("getComputedStyle(document.getElementById('ok')).display"))
        assertTrue("own files still load", "/clip.mp4" in site.asked)
    }

    /** Needs the internet: fetches the real lists and compiles them on the phone. */
    @Test fun listsUpdateOnThePhone() {
        app.shields.update()
        assertEquals("", app.shields.check("https://pagead2.googlesyndication.com/pagead/js/a.js", "https://news.example/", listOf("script")))
        assertNull(app.shields.check("https://news.example/app.js", "https://news.example/", listOf("script")))
        assertTrue(app.settings.shieldsUpdatedAt > 0)
        app.shields.start() // the saved copy loads again after a restart
        assertTrue(app.shields.ready)
    }

    /** Pages made here under the sites' names: nothing is asked of the real ones. */
    private fun pretend(url: String, page: String) {
        open("/before", "x")
        ui { tab.web!!.loadDataWithBaseURL(url, "<!doctype html><title>T</title>$page", "text/html", "utf-8", url) }
        until("page") { tab.url == url && tab.title == "T" }
        Thread.sleep(500)
    }

    @Test fun youTubesAdSlotsNeverReachItsPlayer() {
        pretend("https://m.youtube.com/watch?v=abcdefghijk", "x")
        assertEquals("""{"videoDetails":1}""", js("""JSON.stringify(JSON.parse('{"adPlacements":[1],"adSlots":[1],"videoDetails":1}'))"""))
        pretend("https://news.example/", "x")
        assertEquals("other sites are left alone", """{"adSlots":[1]}""", js("""JSON.stringify(JSON.parse('{"adSlots":[1]}'))"""))
    }

    @Test fun facebookDoesNotAskForItsApp() {
        fun sheet(id: String, label: String) = "<div id='$id' class='m fixed-container bottom' style='position:fixed;bottom:0'><div><div role='button' aria-label='$label'>$label</div></div></div>"
        pretend("https://m.facebook.com/story", "<div id='top' data-log-comp-type='navbar:open_app'>Open app</div>" + sheet("en", "Open app") + sheet("th", "เปิดแอพ") + sheet("other", "Send comment") +
            "<div role='dialog' id='page' style='height:9000px'><div id='second' style='position:fixed;bottom:0'><div role='dialog' aria-modal='true'><p><span role='button' aria-label='Open app'>Open app</span></p></div></div></div>" +
            "<script>document.documentElement.style.overflow='hidden'</script>")
        fun shown(id: String) = js("getComputedStyle(document.getElementById('$id')).display") != "none"
        val end = System.currentTimeMillis() + 10_000
        while (listOf("top", "en", "th", "second").any(::shown) && System.currentTimeMillis() < end) Thread.sleep(200)
        assertEquals("prompts gone", emptyList<String>(), listOf("top", "en", "th", "second").filter(::shown))
        assertTrue("other sheets and the page stay", shown("other") && shown("page"))
        assertEquals("the page scrolls again", "visible", js("getComputedStyle(document.documentElement).overflowY"))
    }

    /** From uBlock's real release, as every phone does it when there is a newer one. */
    @Test fun phoneMakesTheHelpersItself() {
        val out = java.io.File(app.cacheDir, "made.dat")
        val version = app.assets.open("shields/helpers.version").use { it.readBytes().decodeToString() }
        val zip = java.net.URL(Helpers.release(version)).openStream().use { it.readBytes() }
        Helpers.make(app, zip.inputStream(), out)
        assertArrayEquals("same as made on the PC", app.assets.open("shields/resources.dat").use { it.readBytes() }, out.readBytes())
        // A release that isn't what it used to be is refused.
        val odd = java.io.ByteArrayOutputStream().also { o -> java.util.zip.ZipOutputStream(o).use { it.putNextEntry(java.util.zip.ZipEntry("x/js/resources/scriptlets.js")); it.write("export const builtinScriptlets=[]".toByteArray()) } }
        out.delete()
        assertThrows(java.util.concurrent.ExecutionException::class.java) { Helpers.make(app, odd.toByteArray().inputStream(), out) }
        assertFalse(out.exists())
    }

    @Test fun brokenBlockListsRepairThemselves() {
        val v = BuildConfig.VERSION_CODE
        val lists = java.io.File(app.filesDir, "shields-$v.dat"); val helpers = java.io.File(app.filesDir, "helpers-$v-9.9.dat"); val old = java.io.File(app.filesDir, "helpers-1-1.0.dat")
        fun works() = assertEquals("", app.shields.check("https://pagead2.googlesyndication.com/pagead/js/a.js", "https://news.example/", listOf("script")))
        fun youTube() = assertTrue("helpers", app.shields.cosmetics("https://m.youtube.com/watch?v=x")!!.script.length > 20_000)
        val before = app.settings.shieldsUpdatedAt
        try {
            for (f in listOf(lists, helpers, old)) f.writeText("half a file")
            app.settings.shieldsUpdatedAt = 5L
            app.shields.start()
            works(); youTube()
            assertEquals("fetched again soon", 0L, app.settings.shieldsUpdatedAt)
            assertEquals("broken ones are gone", listOf(false, false, false), listOf(lists, helpers, old).map { it.exists() })
            helpers.writeText("half a file")
            app.shields.start()
            works(); youTube(); assertFalse(helpers.exists())
        } finally { app.settings.shieldsUpdatedAt = before }
    }

    @Test fun shieldsCanBeTurnedOffForOneSite() {
        app.settings.shieldsOffHosts += "127.0.0.1"
        try { open("/ads", adPage); Thread.sleep(1500); assertEquals(0, tab.blocked) } finally { app.settings.shieldsOffHosts -= "127.0.0.1" }
    }

    @Test fun pageCannotJumpToAStoreByItself() {
        open("/jump", "<p>x</p><script>setTimeout(()=>location='market://details?id=evil',200);setTimeout(()=>location='intent://a#Intent;scheme=x;package=evil;end',500)</script>")
        Thread.sleep(2000)
        assertNull(state.question)
        assertTrue(tab.url.endsWith("/jump"))
        assertEquals(app.packageName, device.currentPackageName)
    }

    @Test fun tappedStoreLinkAsksFirst() {
        open("/tap", "<a href='market://details?id=x' $everywhere>Continue</a>")
        tapPage()
        until("question") { state.question is Question.Install }
        rule.onNodeWithText(rule.activity.getString(R.string.stay)).performClick()
        until("closed") { state.question == null }
        assertEquals(app.packageName, device.currentPackageName)
    }

    @Test fun popupsNeedARealTap() {
        open("/pop", "<div onclick=\"window.open('/child')\" $everywhere>open</div><script>window.open('/ad1');setTimeout(()=>window.open('/ad2'),300)</script>")
        site.pages["/child"] = "<title>Child</title>c"
        Thread.sleep(1200)
        assertEquals(1, state.browser.tabs.size)
        assertFalse(site.asked.any { it.startsWith("/ad") })
        tapPage()
        until("child tab") { state.browser.tabs.size == 2 && tab.title == "Child" }
    }

    @Test fun appFilesAreNeverSavedSilently() {
        open("/apk", "<p>x</p><script>setTimeout(()=>location='/tool.apk',200)</script>")
        until("warning") { state.question is Question.AppFile }
        assertTrue(app.downloads.jobs.value.isEmpty())
        rule.onNodeWithText(rule.activity.getString(R.string.apk_drop)).performClick()
        until("closed") { state.question == null }
        assertTrue(app.downloads.jobs.value.isEmpty())
    }

    @Test fun appPretendingToBeAPdfIsRefused() {
        val job = app.downloads.add("${site.root}/report.pdf", "report.pdf", Kind.FILE, mime = "application/pdf")
        until("refused") { app.downloads.get(job.id)?.state == JobState.FAILED }
        assertNull(app.downloads.get(job.id)?.uri)
    }

    // ---------- Downloads ----------

    private fun finish(job: Job, seconds: Int = 90): Job {
        until("download", seconds) { app.downloads.get(job.id)!!.state.let { it == JobState.DONE || it == JobState.FAILED } }
        return app.downloads.get(job.id)!!.also { assertEquals(it.error, JobState.DONE, it.state) }
    }

    private fun facts(job: Job, key: Int) = MediaMetadataRetriever().run { setDataSource(app, Uri.parse(job.uri)); extractMetadata(key) }

    private fun look(): Lookup.Ready {
        until("lookup", 90) { state.lookup !is Lookup.Working }
        return (state.lookup as? Lookup.Ready) ?: throw AssertionError("lookup: ${state.lookup}")
    }

    @Test fun savesAVideoFromAPageToTheGallery() {
        open("/video", "<video src='/clip.mp4' controls muted></video>")
        until("video noticed") { tab.hasVideo }
        rule.onNodeWithContentDescription(rule.activity.getString(R.string.save_video)).performClick()
        val found = look()
        assertEquals(1, found.items.size)
        rule.waitUntil(5000) { rule.onAllNodes(hasTestTag("download")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("download").performClick()
        until("download list") { state.place == Place.DOWNLOADS && app.downloads.jobs.value.size == 1 }
        val job = finish(app.downloads.jobs.value.single())
        assertEquals("yes", facts(job, MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO))
        assertEquals("yes", facts(job, MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
        app.contentResolver.query(Uri.parse(job.uri), arrayOf(MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.IS_PENDING), null, null, null)!!.use {
            assertTrue(it.moveToFirst()); assertEquals("Movies/Nira/", it.getString(0)); assertEquals(0, it.getInt(1))
        }
        app.downloads.remove(job.id, withFile = true)
        app.contentResolver.query(Uri.parse(job.uri), null, null, null, null)!!.use { assertEquals("file deleted too", 0, it.count) }
    }

    /** A page made here under YouTube's name: nothing is asked of the real one. */
    @Test fun videoChoicesComeFromTheOpenPageAtOnce() {
        val url = "https://m.youtube.com/watch?v=abcdefghijk"
        val page = """<!doctype html><title>T</title><script>ytInitialPlayerResponse={playabilityStatus:{status:"OK"},videoDetails:{videoId:"abcdefghijk",title:"From the page",author:"A",lengthSeconds:"60"},
            streamingData:{adaptiveFormats:[{mimeType:'video/mp4; codecs="avc1.4d"',width:1280,height:720,fps:30,contentLength:"9000000",bitrate:900000},{mimeType:'audio/mp4; codecs="mp4a.40.2"',contentLength:"900000",bitrate:128000}]}}</script>"""
        open("/before", "x")
        ui { tab.web!!.loadDataWithBaseURL(url, page, "text/html", "utf-8", url) }
        until("page") { tab.url == url && tab.title == "T" && tab.hasVideo }
        val start = System.currentTimeMillis()
        ui { state.lookFor(tab.url, emptyList(), tab.title, tab) }
        val m = look().items.single()
        assertTrue("took ${System.currentTimeMillis() - start} ms", System.currentTimeMillis() - start < 1500)
        assertEquals(listOf("From the page", 720), listOf(m.title, m.videos.single().label))
        // The next video is on its way but this page still holds the last one: that mustn't be offered.
        assertEquals("null", js(PageInfo.script("AAAAAAAAAAA")).toString())
    }

    @Test fun savesTheChosenQualityOfAStream() {
        state.let { ui { it.lookFor("${site.root}/hls/master.m3u8") } }
        val m = look().items.single()
        assertEquals(listOf(720, 360), m.videos.map { it.label })
        val job = finish(app.downloads.add(m.source, "stream", Kind.VIDEO, height = 360, referer = m.referer))
        assertEquals("360", facts(job, MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT))
        assertTrue(facts(job, MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toInt() in 5000..7000)
    }

    private fun tracks(job: Job) = MediaExtractor().run {
        setDataSource(app, Uri.parse(job.uri), null)
        (0 until trackCount).map { getTrackFormat(it) }.also { release() }
    }

    /** One language is there, the other is listed but missing: the video still arrives, with what there was. */
    @Test fun savesSubtitlesInsideTheVideo() {
        ui { state.lookFor("${site.root}/hls/subs.m3u8") }
        val m = look().items.single()
        assertEquals(listOf("th", "en"), m.subs.map { it.lang })
        rule.waitUntil(5000) { rule.onAllNodes(hasTestTag("more")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("more").performClick()
        rule.waitUntil(5000) { rule.onAllNodes(hasTestTag("subs")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("th", app.settings.subLang)
        rule.onNodeWithTag("subLanguage").performScrollTo().performClick()
        rule.onNode(hasText(language("en")) and isSelectable()).performClick()
        rule.onNodeWithTag("download").performScrollTo().performClick()
        until("job") { app.downloads.jobs.value.isNotEmpty() }
        assertEquals("English in front when chosen", "en", app.downloads.jobs.value.single().subs?.substringBefore(','))
        app.downloads.jobs.value.forEach { app.downloads.remove(it.id, true) }
        val job = finish(app.downloads.add(m.source, "subs", Kind.VIDEO, height = 360, referer = m.referer, subs = "en,th"))
        val found = tracks(job).map { it.getString("mime") to it.getString("language") }
        assertTrue("$found", found.any { it.first!!.startsWith("video/") } && found.any { it.first!!.startsWith("audio/") })
        assertEquals("$found", listOf("eng"), found.filter { it.first!!.startsWith("text/") || it.first == "application/x-subrip" }.map { it.second })
        assertEquals("remembers what is really in there", "en", job.subs)
    }

    /** Only English there: the Thai is made on the phone, and put in front. */
    @Test fun makesThaiSubtitlesFromEnglish() {
        ui { state.lookFor("${site.root}/hls/english.m3u8") }
        val m = look().items.single()
        assertEquals(listOf("th", "en"), m.subs.map { it.lang })
        val job = finish(app.downloads.add(m.source, "thai", Kind.VIDEO, height = 360, referer = m.referer, subs = SubtitlePicker.pack(m.subs)))
        assertEquals("th,en", job.subs)
        val at = tracks(job).indexOfFirst { it.getString("language") == "tha" }
        val text = MediaExtractor().run {
            setDataSource(app, Uri.parse(job.uri), null); selectTrack(at)
            val b = java.nio.ByteBuffer.allocate(4096); val all = StringBuilder()
            while (true) { val n = readSampleData(b, 0); if (n < 0) break; all.append(String(b.array(), 0, n)).append('|'); advance() }
            release(); all.toString()
        }
        assertTrue(text, Regex("[ก-๛]{4}").containsMatchIn(text) && "Second line" !in text)
    }

    // ---------- Updates ----------

    /** The real thing, from the internet: whatever comes in has to work here. */
    @Test fun videoToolUpdatesItself() {
        app.media.update()
        assertTrue("${app.settings.toolCheckedAt}", System.currentTimeMillis() - app.settings.toolCheckedAt < 60_000)
        assertTrue(app.media.version(), Regex("20\\d\\d\\.\\d\\d").containsMatchIn(app.media.version()))
        assertTrue(app.media.look("${site.root}/hls/master.m3u8", null).isNotEmpty())
    }

    @Test fun brokenVideoToolIsPutBack() {
        app.media.prepare()
        val good = app.media.tool.readBytes()
        assertFalse(app.media.update { app.media.tool.writeText("import nothing_like_this"); true })
        assertArrayEquals(good, app.media.tool.readBytes())
        assertThrows(java.io.IOException::class.java) { app.media.update { app.media.tool.delete(); throw java.io.IOException("cut off") } }
        assertArrayEquals(good, app.media.tool.readBytes())
        app.media.forget()
        assertTrue(app.media.look("${site.root}/hls/master.m3u8", null).isNotEmpty())
    }

    @Test fun asksOnceToKeepItselfUpToDate() {
        org.junit.Assume.assumeFalse(app.appUpdate.allowed)
        assertTrue(app.appUpdate.possible)
        ui { app.settings.installAsked = false }
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("allowUpdates").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(app.getString(R.string.later)).performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("allowUpdates").fetchSemanticsNodes().isEmpty() }
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
        assertEquals(0, rule.onAllNodesWithTag("allowUpdates").fetchSemanticsNodes().size)
    }

    @Test fun aboutTellsTheVersionAndWhetherItIsTheNewest() {
        app.settings.appFound = ""
        app.settings.appCheckedAt = 0
        ui { state.go(Place.ABOUT) }
        rule.onNodeWithTag("version", useUnmergedTree = true).assertTextContains(BuildConfig.VERSION_NAME, substring = true)
        rule.onNodeWithTag("updateStatus", useUnmergedTree = true).assertTextEquals(app.getString(R.string.a_never))
        // Nothing newer than this one.
        site.pages["/nira.json"] = """{"versionCode":1,"versionName":"0.1","apk":{}}"""
        assertNull(AppUpdate(app, "${site.root}/nira.json").check())
        rule.waitForIdle()
        rule.onNodeWithTag("updateStatus", useUnmergedTree = true).assertTextEquals(app.getString(R.string.up_to_date))
        // Found earlier, not installed yet. And no longer news once that version is the one running.
        app.settings.appFound = "99999 9.9"
        rule.waitForIdle()
        rule.onNodeWithTag("updateStatus", useUnmergedTree = true).assertTextEquals(app.getString(R.string.update_ready, "9.9"))
        app.settings.appFound = "${BuildConfig.VERSION_CODE} ${BuildConfig.VERSION_NAME}"
        rule.waitForIdle()
        rule.onNodeWithTag("updateStatus", useUnmergedTree = true).assertTextEquals(app.getString(R.string.up_to_date))
    }

    @Test fun showsTheLicencesOfWhatIsInside() {
        ui { state.go(Place.ABOUT) }
        rule.onNodeWithTag("licences").performScrollTo().performClick()
        until("licences") { state.place == Place.LICENCES }
        rule.waitUntil(5000) { rule.onAllNodes(hasText("WITHOUT ANY WARRANTY", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("licenceText", useUnmergedTree = true).performScrollToNode(hasText("FFmpeg\nGPL-3.0", substring = true))
        rule.onNodeWithTag("licenceText", useUnmergedTree = true).performScrollToNode(hasTestTag("source"))
        rule.onNodeWithTag("source", useUnmergedTree = true).assertIsDisplayed()
        ui { state.back() }
        assertEquals(Place.ABOUT, state.place)
    }

    @Test fun refusesAnUpdateThatIsNotOurs() {
        val me = InstrumentationRegistry.getInstrumentation().context.packageCodePath // signed by us, but another app
        val apk = java.io.File(me).readBytes()
        val sha = java.security.MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
        fun offer(sum: String): Throwable? {
            val abi = android.os.Build.SUPPORTED_ABIS[0]
            site.pages["/nira.json"] = """{"versionCode":99,"versionName":"9","apk":{"$abi":{"url":"${site.root}/new.apk","sha256":"$sum"}}}"""
            site.files["/new.apk"] = apk
            val update = AppUpdate(app, "${site.root}/nira.json")
            return runCatching { update.check() }.exceptionOrNull().also { assertNull(update.ready) }
        }
        assertTrue(offer("00").toString(), "announced" in offer("00")!!.message!!)
        assertTrue(offer(sha).toString(), "signed" in offer(sha)!!.message!!)
    }

    // ---------- In the background ----------

    private val sound get() = app.getSystemService(AudioManager::class.java)
    private val time get() = (js("document.querySelector('video').currentTime") as Number).toDouble()

    private fun playPageAndLeave() {
        open("/play", "<video src='/clip.mp4' loop playsinline></video><div onclick=\"document.querySelector('video').play()\" $everywhere>play</div>")
        tapPage()
        val start = System.currentTimeMillis()
        // The loudspeaker of a busy emulator can take seconds to start.
        while (time <= 0.3 && System.currentTimeMillis() < start + 8000) Thread.sleep(200)
        assertTrue("playing: at $time, paused ${js("document.querySelector('video').paused")}", time > 0.3)
        android.util.Log.i("TIME", "played after ${System.currentTimeMillis() - start} ms")
        device.pressHome()
        Thread.sleep(2500)
    }

    @Test fun pageKeepsPlayingInTheBackground() {
        // The test runner knows an activity by its intent, so come back with the same one.
        val again = ui { Intent(rule.activity.intent).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        playPageAndLeave()
        assertNotNull("kept", PagePlayService.tab)
        val before = time; Thread.sleep(2000)
        assertTrue("still running", time != before && js("document.visibilityState") == "visible")
        device.executeShellCommand("cmd media_session dispatch pause"); Thread.sleep(1500)
        assertEquals(true, js("document.querySelector('video').paused"))
        device.executeShellCommand("cmd media_session dispatch play"); Thread.sleep(1500)
        assertEquals(false, js("document.querySelector('video').paused"))
        val page = ui { tab.web!! }
        app.startActivity(again)
        Thread.sleep(3000)
        assertNull("let go when back", PagePlayService.tab)
        val paused = CompletableFuture<String>()
        page.post { page.evaluateJavascript("document.querySelector('video').paused") { paused.complete(it) } }
        assertEquals("plays on in front", "false", paused.get(10, TimeUnit.SECONDS))
    }

    /** A page that, like YouTube, stops its video when it learns that it is hidden. */
    private fun playPageThatStopsWhenHidden(path: String): Tab {
        open(path, "<video src='/clip.mp4' loop playsinline></video><script>var hidden=0;document.addEventListener('visibilitychange',function(){if(document.hidden){hidden++;document.querySelector('video').pause()}})</script>" +
            "<div onclick=\"document.querySelector('video').play()\" $everywhere>play</div>")
        tapPage()
        val end = System.currentTimeMillis() + 10_000
        while (time <= 0.3 && System.currentTimeMillis() < end) Thread.sleep(200)
        assertTrue("playing", time > 0.3)
        return tab
    }

    @Test fun songGoesOnInAnotherTab() {
        fun paused(t: Tab) = js("document.querySelector('video').paused", t)
        val song = playPageThatStopsWhenHidden("/song")
        ui { state.browser.add() }
        until("kept") { PagePlayService.tab === song }
        Thread.sleep(2000)
        assertEquals("plays under the new tab", false, paused(song)); assertEquals(0, js("hidden", song))
        rule.onNodeWithTag("search").assertIsDisplayed()

        // Reading something else, also with a frame in it, and going from there to yet another tab.
        open("/read", "<iframe src='/frame'></iframe><div onclick='window.hit=1' $everywhere>read</div>")
        tapPage(); Thread.sleep(500)
        assertEquals("taps reach the page that is seen", 1, js("window.hit"))
        val read = tab
        ui { state.browser.add(after = read) }
        Thread.sleep(1500)
        assertTrue("the song stays the one that is kept", ui { PagePlayService.tab === song && song.shelved && !read.shelved })
        assertEquals(false, paused(song))

        // From the notification, and with the app out of sight.
        device.executeShellCommand("cmd media_session dispatch pause"); Thread.sleep(1500)
        assertEquals(true, paused(song))
        device.executeShellCommand("cmd media_session dispatch play"); Thread.sleep(1500)
        assertEquals(false, paused(song))

        ui { state.browser.select(song) }; rule.waitForIdle()
        until("let go") { PagePlayService.tab == null && !song.shelved && song.web!!.isAttachedToWindow }
        Thread.sleep(1000)
        assertEquals("plays on in front", false, paused(song)); assertEquals(0, js("hidden", song))

        // There and back within one moment.
        ui { state.browser.add(after = song); state.browser.select(song) }; rule.waitForIdle()
        Thread.sleep(1500)
        assertTrue("on screen", ui { PagePlayService.tab == null && !song.shelved && song.web!!.isAttachedToWindow })
        assertEquals(false, paused(song))
        ui { val other = state.browser.add(after = song); state.browser.close(song); assertTrue(other === tab) }
        until("closing its tab ends it") { PagePlayService.tab == null && song.web == null }
    }

    @Test fun songUnderAnotherTabPlaysOnWhenTheAppIsLeft() {
        val again = ui { Intent(rule.activity.intent).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        val song = playPageThatStopsWhenHidden("/song")
        ui { state.browser.add() }
        until("kept") { PagePlayService.tab === song }
        device.pressHome(); Thread.sleep(3000)
        assertEquals(false, js("document.querySelector('video').paused", song)); assertEquals(0, js("hidden", song))
        app.startActivity(again); Thread.sleep(3000)
        assertTrue("still kept", ui { PagePlayService.tab === song })
        assertEquals(false, js("document.querySelector('video').paused", song))
        ui { state.browser.add(after = song) }

        // The newer video is the one that is heard and kept.
        val second = playPageThatStopsWhenHidden("/second")
        Thread.sleep(1000)
        assertEquals(true, js("document.querySelector('video').paused", song))
        ui { state.browser.add(after = second) }
        until("the newer one is kept") { PagePlayService.tab === second && !song.shelved }
        Thread.sleep(1000)
        assertEquals(false, js("document.querySelector('video').paused", second))
    }

    @Test fun songStopsInAnotherTabWhenNotWanted() {
        app.settings.playOn = false
        try {
            val song = playPageThatStopsWhenHidden("/song")
            ui { state.browser.add() }
            Thread.sleep(1500)
            assertNull(PagePlayService.tab)
            assertEquals(true, js("document.querySelector('video').paused", song))
        } finally { app.settings.playOn = true }
    }

    @Test fun phoneStaysAwakeUntilTheNextSong() {
        // Like a YouTube playlist: some seconds of silence, then the page plays on by itself.
        open("/songs", "<video src='/clip.mp4' playsinline></video><script>var n=0,V=document.querySelector('video');V.onended=function(){setTimeout(function(){n++;V.src='/clip.mp4?'+n;V.play()},9000)}</script>" +
            "<div onclick='V.play()' $everywhere>play</div>")
        fun awake() = device.executeShellCommand("dumpsys power").lines().any { "PARTIAL_WAKE_LOCK" in it && "nira:page" in it }
        tapPage(); Thread.sleep(1500)
        try {
            device.pressHome(); Thread.sleep(500); device.sleep(); Thread.sleep(2000)
            assertNotNull("kept", PagePlayService.tab)
            val end = System.currentTimeMillis() + 25_000
            var silent = 0
            while (js("n") != 1 && System.currentTimeMillis() < end) { if (js("V.ended") == true) silent++; assertTrue("awake", awake()); Thread.sleep(300) }
            assertEquals("next song", 1, js("n")); assertTrue("was silent $silent", silent > 10)
            Thread.sleep(1000)
            device.executeShellCommand("cmd media_session dispatch pause"); Thread.sleep(4000)
            assertEquals(true, js("V.paused")); assertFalse("may sleep once paused", awake())
        } finally { device.wakeUp(); device.executeShellCommand("wm dismiss-keyguard") }
    }

    /** A page like YouTube's whose songs follow each other only after a long wait, and what the video tool would say about them. */
    private fun songs(b: String, c: String) {
        val follows = """{"song-aaaaaa":"song-bbbbbb","song-bbbbbb":"song-cccccc"}"""
        val size = InstrumentationRegistry.getInstrumentation().context.assets.open("clip.mp4").use { it.readBytes().size }
        listOf("song-bbbbbb" to b, "song-cccccc" to c).forEach { (id, file) ->
            val url = "https://www.youtube.com/watch?v=$id"
            java.io.File(app.cacheDir, "known").apply { mkdirs() }.resolve(Integer.toHexString(url.hashCode()) + url.length + ".json")
                .writeText("""{"title":"Title $id","formats":[{"ext":"m4a","vcodec":"none","acodec":"mp4a","protocol":"http","filesize":$size,"url":"${site.root}$file","http_headers":{"X-Test":"1"}}]}""")
        }
        pretend("https://m.youtube.com/watch?v=song-aaaaaa", "<video src='${site.root}/clip.mp4' playsinline></video><script>var over=0,F=$follows,V=document.querySelector('video');V.onended=function(){over++};window.ytcfg={get:function(){return {}}};" +
            // Goes to another video without loading a page, as YouTube does.
            "document.addEventListener('click',function(e){var a=e.target.closest('a');if(!a)return;e.preventDefault();history.pushState(null,'',a.href);V.src='${site.root}/clip.mp4?'+a.href.split('v=')[1];V.play()});" +
            "window.fetch=function(u,o){var n=F[JSON.parse(o.body).videoId];return Promise.resolve({json:function(){return {contents:{singleColumnWatchNextResults:{autoplay:{autoplay:{sets:[{mode:'NORMAL',autoplayVideo:n&&{watchEndpoint:{videoId:n}}}]}}}}}}})}</script>" +
            "<div onclick='V.play();V.playbackRate=.5' $everywhere>play</div>")
        tapPage(); Thread.sleep(700)
        assertEquals("plays", false, js("V.paused"))
    }

    /** Nira's own player sounds. A page's player can't be told this way: it holds on to the loudspeaker after it has stopped. */
    private fun ownSound() = app.getSystemService(android.media.AudioManager::class.java).activePlaybackConfigurations.any { it.audioAttributes.contentType == android.media.AudioAttributes.CONTENT_TYPE_MUSIC }

    /** Milliseconds without sound until [done]. */
    private fun silence(seconds: Int, done: () -> Boolean): Long {
        val end = System.currentTimeMillis() + seconds * 1000
        var silent = 0L
        while (!ui(done)) { assertTrue("too long", System.currentTimeMillis() < end); val t = System.currentTimeMillis(); Thread.sleep(25); if (!ownSound() && js("V.paused||V.ended") == true) silent += System.currentTimeMillis() - t }
        return silent
    }

    @Test fun nextSongFollowsAtOnceWithTheScreenOff() {
        songs("/clip.mp4", "/clip.mp4")
        fun shows(title: String) = title in device.executeShellCommand("dumpsys media_session")
        try {
            device.pressHome(); Thread.sleep(300); device.sleep()
            val first = silence(25) { PagePlayService.carries(tab) }
            Thread.sleep(500); assertTrue("title", shows("Title song-bbbbbb")); assertEquals("the page stopped before it went on by itself", 0, js("over")); assertEquals(true, js("V.paused"))
            device.executeShellCommand("cmd media_session dispatch pause")
            until("paused", 2) { !ownSound() }
            device.executeShellCommand("cmd media_session dispatch play"); Thread.sleep(300)
            var end = 0L
            val second = silence(15) { if (end == 0L && shows("Title song-cccccc")) end = System.currentTimeMillis() + 1000; end > 0 && System.currentTimeMillis() > end }
            android.util.Log.i("TIME", "silent for $first and $second ms")
            assertTrue("silent for $first and $second ms", first < 600 && second < 600)
            // Nothing follows the last one.
            silence(15) { !PagePlayService.carries(tab) }
        } finally { device.wakeUp(); device.executeShellCommand("wm dismiss-keyguard") }
    }

    @Test fun pageGetsItsSongBackInFront() {
        songs("/clip.mp4", "/clip.mp4")
        val steps = js("history.length") as Int
        device.pressHome()
        silence(25) { PagePlayService.carries(tab) }
        app.getSystemService(android.app.ActivityManager::class.java).appTasks.first().moveToFront()
        until("page takes over", 15) { !PagePlayService.carries(tab) }
        // The clip lasts six seconds: on a busy phone the song after it may have begun meanwhile.
        val song = listOf("?v=song-bbbbbb", "?v=song-cccccc").indexOf(js("location.search")) + 1
        assertTrue("a song that sounded " + js("location.search"), song > 0)
        assertEquals("heard", false, js("V.paused||V.muted"))
        assertEquals("the page knows what came before", steps + song, js("history.length"))
    }

    private fun over(what: WhenOver) = ui { app.settings.whenOver = what; tab.tellWhenOver() }

    @Test fun nothingSuggestedFollowsWhenNotWanted() {
        songs("/clip.mp4", "/clip.mp4")
        over(WhenOver.STOP)
        device.pressHome()
        val end = System.currentTimeMillis() + 20_000
        while (js("V.paused") != true && System.currentTimeMillis() < end) Thread.sleep(200)
        Thread.sleep(1500)
        assertEquals("stopped, back at the start", true, js("V.paused&&V.currentTime<.1"))
        assertEquals("the page never learns that it is over", 0, js("over")); assertFalse(ui { PagePlayService.carries(tab) })
        js("V.play();1"); Thread.sleep(1000)
        assertTrue("from the start when played again", time in 0.2..4.0 && js("V.paused") == false)
        over(WhenOver.AGAIN); js("V.playbackRate=1;V.currentTime=5;1"); Thread.sleep(2500)
        assertTrue("over and over", time in 0.2..4.0 && js("V.paused") == false); assertEquals(0, js("over"))
    }

    @Test fun oneSongOfALongVideoOverAndOver() {
        pretend("https://m.youtube.com/watch?v=song-aaaaaa", "<video src='${site.root}/clip.mp4' muted playsinline></video><script>var over=0,V=document.querySelector('video');V.onended=function(){over++};window.ytcfg={get:function(){return {}}};" +
            "function mark(t,at){return {macroMarkersListItemRenderer:{title:{simpleText:t},onTap:{watchEndpoint:{startTimeSeconds:at}}}}}" +
            "window.fetch=function(){return Promise.resolve({json:function(){return {a:[mark('First',0),mark('Second',2),mark('Third',4)]}}})}</script><div onclick='V.play()' $everywhere>play</div>")
        tapPage(); app.settings.loopPart = true
        try {
            rule.runOnUiThread { rule.activity.state.sheet = Sheet.PARTS }
            rule.waitUntil(8000) { rule.onAllNodes(hasText("Second")).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Second").performClick()
            val seen = (1..30).map { Thread.sleep(200); time }.drop(5)
            assertTrue("stays inside $seen", seen.all { it in 1.7..4.4 }); assertTrue("goes back $seen", seen.zipWithNext().any { (a, b) -> b < a - 1 })
            ui { tab.playPart(Part("Third", 4, null), true) }
            Thread.sleep(4000); assertEquals("the last one too", 0, js("over")); assertTrue("$time", time >= 3.7)
            js("V.currentTime=1;1"); Thread.sleep(2600); assertTrue("moved away by hand: plays on, $time", time > 2.2)
        } finally { app.settings.loopPart = false }
    }

    @Test fun ownPlaylistIsPlayedToItsEnd() {
        fun list(now: Int, name: String) {
            val rows = listOf("song-aaaaaa", "song-bbbbbb").mapIndexed { i, id -> "<ytm-playlist-panel-video-renderer aria-selected=${i == now}><a href='/watch?v=$id&list=$name'>$id</a></ytm-playlist-panel-video-renderer>" }.joinToString("")
            pretend("https://m.youtube.com/watch?v=${if (now == 0) "song-aaaaaa" else "song-bbbbbb"}&list=$name", "<video src='${site.root}/clip.mp4' muted playsinline></video><script>var over=0,went='',V=document.querySelector('video');V.onended=function(){over++};" +
                "document.addEventListener('click',function(e){var a=e.target.closest('a');if(a){e.preventDefault();went=a.textContent}})</script><div onclick='V.currentTime=4;V.play()' $everywhere>play</div>$rows")
            ui { tab.tellWhenOver() }; tapPage()
            val end = System.currentTimeMillis() + 12_000
            while (js("over>0||went!=''||V.paused&&V.currentTime<.1&&V.played.length>0") != true && System.currentTimeMillis() < end) Thread.sleep(200)
            Thread.sleep(700)
        }
        over(WhenOver.STOP)
        list(0, "PLmine"); assertEquals("the page goes on to the next of the list", 1, js("over"))
        list(0, "RDmix"); assertEquals("a mix is only suggestions", 0, js("over")); assertEquals(true, js("V.paused"))
        list(1, "PLmine"); assertEquals("stops after the last", 0, js("over")); assertEquals(true, js("V.paused"))
        over(WhenOver.AGAIN)
        list(1, "PLmine"); assertEquals("starts the list again", "song-aaaaaa", js("went")); assertEquals(0, js("over"))
    }

    @Test fun pagePlaysOnWhenTheNextSongCannotBeHad() {
        songs("/gone", "/gone")
        device.pressHome()
        until("asked", 20) { site.asked.any { it.startsWith("/gone") } }
        val end = System.currentTimeMillis() + 15_000
        while (js("over") != 1 && System.currentTimeMillis() < end) Thread.sleep(200)
        assertEquals("the page came to its own end", 1, js("over")); assertFalse(ui { PagePlayService.carries(tab) })
        assertEquals("asked once, not again and again", 1, site.asked.count { it.startsWith("/gone") })
    }

    @Test fun fullscreenPageKeepsPlayingInTheBackground() {
        // Like YouTube: the page pauses by itself as soon as it learns that it is hidden.
        open("/full", "<div id=box><video src='/clip.mp4' loop playsinline></video></div><script>window.log=[];var V=document.querySelector('video');['play','pause','playing'].forEach(function(n){V.addEventListener(n,function(){log.push(n+Math.round(performance.now()))})});document.addEventListener('fullscreenchange',function(){log.push('full'+!!document.fullscreenElement+Math.round(performance.now()))});document.addEventListener('visibilitychange',function(){log.push(document.visibilityState+Math.round(performance.now()));if(document.hidden)document.querySelector('video').pause()})</script>" +
            "<div onclick=\"document.querySelector('video').play();document.querySelector('#box').requestFullscreen()\" $everywhere>play</div>")
        tapPage()
        until("fullscreen") { rule.activity.isFull }; Thread.sleep(2000)
        assertTrue("playing " + js("log.join()"), time > 0.3)
        device.pressHome(); Thread.sleep(3000)
        assertEquals("the page isn't told " + js("log.join()"), "visible", js("document.visibilityState"))
        assertNotNull("kept", PagePlayService.tab)
        val before = time; Thread.sleep(2000)
        assertTrue("still running", time != before && js("document.querySelector('video').paused") == false)
        // The next video may start outside fullscreen while nobody is looking.
        js("document.exitFullscreen();1"); Thread.sleep(1500)
        assertEquals("still not told", "visible", js("document.visibilityState"))
        assertEquals(false, js("document.querySelector('video').paused"))
    }

    @Test fun fullscreenPageStopsWhenBackgroundPlayIsOff() {
        app.settings.playOn = false
        try {
            open("/full", "<div id=box><video src='/clip.mp4' loop playsinline></video></div><div onclick=\"document.querySelector('video').play();document.querySelector('#box').requestFullscreen()\" $everywhere>play</div>")
            tapPage()
            until("fullscreen") { rule.activity.isFull }; Thread.sleep(1500)
            device.pressHome(); Thread.sleep(2500)
            assertNull(PagePlayService.tab)
            assertEquals("hidden", js("document.visibilityState"))
        } finally { app.settings.playOn = true }
    }

    @Test fun pageStopsWhenBackgroundPlayIsOff() {
        app.settings.playOn = false
        try {
            playPageAndLeave()
            assertNull(PagePlayService.tab)
            assertEquals("hidden", js("document.visibilityState"))
        } finally { app.settings.playOn = true }
    }

    @Test fun savedFileKeepsPlayingWithTheScreenOff() {
        val job = finish(app.downloads.add("${site.root}/clip.mp4", "clip", Kind.VIDEO))
        ui { PlayerActivity.play(rule.activity, job) }
        until("sound") { PlaybackService.running && sound.isMusicActive }
        try {
            device.sleep(); Thread.sleep(2500)
            assertTrue("sound with the screen off", PlaybackService.running && sound.isMusicActive)
        } finally { device.wakeUp(); device.executeShellCommand("wm dismiss-keyguard") }
        Thread.sleep(1500)
        device.pressBack()
        until("back ends a video") { !sound.isMusicActive }
    }

    // ---------- Playlists ----------

    private fun song(name: String) = finish(app.downloads.add("${site.root}/clip.mp4", name, Kind.AUDIO))
    private fun appear(tag: String) = rule.waitUntil(10_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    private fun <T> withPlayer(f: (MediaController) -> T): T {
        val c = ui { MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync() }.get(10, TimeUnit.SECONDS)
        try { return f(c) } finally { ui { c.stop(); c.clearMediaItems(); c.release() } }
    }

    /** Made by hand, played, left with the Home button and the screen off: the six second songs come round again. */
    @Test fun playlistGoesRoundInTheBackground() {
        val one = song("one"); val two = song("two")
        ui { state.go(Place.DOWNLOADS) }
        appear("playlists"); rule.onNodeWithTag("playlists").performScrollTo().performClick()
        appear("newPlaylist"); rule.onNodeWithTag("newPlaylist").performClick()
        appear("playlistName"); rule.onNodeWithTag("playlistName").performTextReplacement("Mine")
        rule.onNodeWithTag("playlistCreate").performClick()
        appear("playlist")
        val list = app.playlists.all.value.single()
        app.playlists.add(list.id, one.id); app.playlists.add(list.id, two.id); app.playlists.add(list.id, one.id)
        assertEquals(listOf(one.id, two.id), app.playlists.all.value.single().jobs)
        app.playlists.move(list.id, two.id, -1)
        assertEquals("kept", listOf(two.id, one.id), Playlists(app.db).all.value.single().jobs)
        rule.onNodeWithTag("playlist").performClick()
        appear("playAll"); rule.onNodeWithTag("playAll").performClick()
        until("sound") { PlaybackService.running && sound.isMusicActive }
        withPlayer { p ->
            val heard = mutableListOf<String>()
            try {
                device.pressHome(); Thread.sleep(500); device.sleep()
                val end = System.currentTimeMillis() + 30_000
                while (heard.size < 4 && System.currentTimeMillis() < end) {
                    val now = ui { p.currentMediaItem?.mediaId.orEmpty() }
                    if (heard.lastOrNull() != now) heard += now
                    Thread.sleep(300)
                }
                assertEquals(listOf(two.uri, one.uri, two.uri, one.uri), heard)
                assertTrue(sound.isMusicActive)
            } finally { device.wakeUp(); device.executeShellCommand("wm dismiss-keyguard") }
        }
        app.downloads.remove(one.id, true)
        assertEquals("a deleted song leaves its lists", listOf(two.id), app.playlists.all.value.single().jobs)
    }

    @Test fun playlistRepeatsOneSongAndPassesAMissingFile() {
        val jobs = listOf(song("one"), song("gone"), song("three"))
        app.contentResolver.delete(Uri.parse(jobs[1].uri), null, null)
        app.settings.repeat = Repeat.ONE
        ui { PlayerActivity.playAll(rule.activity, jobs, 0, false) }
        until("sound") { PlaybackService.running && sound.isMusicActive }
        withPlayer { p ->
            Thread.sleep(8500)
            assertEquals("the same song again", jobs[0].uri, ui { p.currentMediaItem?.mediaId }); assertTrue(ui { p.isPlaying })
            ui { p.seekToNextMediaItem() }
            until("over the missing one", 10) { p.currentMediaItem?.mediaId == jobs[2].uri && p.isPlaying }
            // A single file afterwards ends by itself, and the choice for the lists stays.
            ui { PlayerActivity.play(rule.activity, jobs[0]) }
            until("one file", 10) { p.mediaItemCount == 1 && p.repeatMode == androidx.media3.common.Player.REPEAT_MODE_OFF }
            Thread.sleep(500)
            assertEquals(Repeat.ONE, app.settings.repeat)
        }
    }

    /** Home makes a video small; the hide button takes the window away and leaves the sound. */
    @Test fun smallWindowCanBeHiddenWhileTheSoundGoesOn() {
        val job = finish(app.downloads.add("${site.root}/clip.mp4", "clip", Kind.VIDEO))
        fun windows() = device.executeShellCommand("dumpsys activity activities").lines().count { "mode=pinned" in it || "windowingMode=pinned" in it || "mWindowingMode=pinned" in it }
        ui { PlayerActivity.play(rule.activity, job) }
        until("sound") { PlaybackService.running && sound.isMusicActive }
        withPlayer { p ->
            ui { p.repeatMode = androidx.media3.common.Player.REPEAT_MODE_ONE }
            Thread.sleep(1000)
            device.pressHome()
            until("small window", 10) { windows() > 0 }
            Thread.sleep(1500)
            // Exactly what its button sends.
            app.sendBroadcast(Intent("app.nira.browser.HIDE").setPackage(app.packageName))
            until("window gone", 10) { windows() == 0 }
            Thread.sleep(2000)
            assertTrue("sound goes on", ui { p.isPlaying } && sound.isMusicActive)
        }
    }

    @Test fun savesSoundWithOneTap() {
        ui { state.lookFor("${site.root}/hls/master.m3u8") }
        look()
        rule.waitUntil(5000) { rule.onAllNodes(hasTestTag("downloadAudio")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("downloadAudio").performClick()
        until("download list") { app.downloads.jobs.value.size == 1 }
        val job = finish(app.downloads.jobs.value.single())
        assertEquals(Kind.AUDIO, job.kind)
        assertNull(facts(job, MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO))
    }

    @Test fun savesSoundAsMp3() {
        val job = finish(app.downloads.add("${site.root}/clip.mp4", "เพลง/ทดสอบ: 1", Kind.AUDIO, audio = "mp3"))
        assertEquals("audio/mpeg", facts(job, MediaMetadataRetriever.METADATA_KEY_MIMETYPE))
        assertNull(facts(job, MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO))
    }

    /** Pauses a file halfway, looks at what is there, and lets it go on. */
    private fun pauseAndGoOn(connections: Int, look: (java.io.File) -> Unit): List<Long> {
        app.settings.connections = connections
        try {
            val job = app.downloads.add("${site.root}/big.zip", "big.zip", Kind.FILE, mime = "application/zip")
            until("some data") { app.downloads.get(job.id)!!.done > 1_500_000 }
            app.downloads.pause(job.id)
            Thread.sleep(1200)
            look(app.downloads.dir(job.id))
            val before = site.asked.size
            app.downloads.resume(job.id)
            val done = finish(job)
            assertArrayEquals(site.big, app.contentResolver.openInputStream(Uri.parse(done.uri))!!.use { it.readBytes() })
            return site.asked.drop(before).filter { it.startsWith("/big.zip@") }.map { it.substringAfter('@').toLong() }
        } finally { app.settings.connections = 8 }
    }

    @Test fun pausedFileContinuesWhereItStopped() {
        var had = 0L
        val again = pauseAndGoOn(1) { had = it.listFiles()!!.single().length() }
        assertTrue("$had", had in 1_500_000..5_500_000)
        assertEquals(listOf(had), again)
    }

    @Test fun fileOverManyConnections() {
        var there = emptyList<Long>()
        val again = pauseAndGoOn(4) { dir -> there = java.io.File(dir, "file.pieces").readLines().drop(1).map { it.toLong() shl 20 } }
        assertTrue("asked=${site.asked}", site.asked.filter { it.startsWith("/big.zip@") }.toSet().size >= 4)
        // The first question only finds out whether the file is still the same.
        assertTrue("there=$there again=$again", there.size < 6 && again.drop(1).none { it in there })
    }

    @Test fun choosesHowManyConnections() {
        ui { state.go(Place.SETTINGS) }
        rule.onNodeWithTag("connections").performScrollTo().performClick()
        rule.onNodeWithText("16").performScrollTo().performClick()
        until("16") { app.settings.connections == 16 }
        ui { app.settings.connections = 8 }
    }

    @Test fun saysSoWhenThereIsNoVideo() {
        site.pages["/plain"] = "<title>Plain</title>nothing"
        ui { state.lookFor("${site.root}/plain") }
        until("answer", 90) { state.lookup is Lookup.Failed }
        assertNotNull((state.lookup as Lookup.Failed).why)
    }
}
