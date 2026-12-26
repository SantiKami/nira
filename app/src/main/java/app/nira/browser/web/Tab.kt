package app.nira.browser.web

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.net.http.SslError
import android.os.Bundle
import android.os.Message
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.webkit.ScriptHandler
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.nira.browser.download.MediaInfo
import app.nira.browser.download.PageInfo
import app.nira.browser.download.Part
import app.nira.browser.download.Parts
import app.nira.browser.nira
import app.nira.browser.play.PagePlayService
import app.nira.browser.play.PlaybackService
import app.nira.browser.play.Song
import app.nira.browser.shields.Shields
import app.nira.browser.shields.strings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/** Lies under everything else, unseen and out of reach, with the size a page had on screen. */
class Shelf(context: Context) : FrameLayout(context) {
    init { alpha = 0f; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS; descendantFocusability = FOCUS_BLOCK_DESCENDANTS }
    override fun dispatchTouchEvent(e: MotionEvent) = false

    fun take(page: View) {
        val size = if (page.width > 0) LayoutParams(page.width, page.height) else LayoutParams(-1, -1)
        (page.parent as? ViewGroup)?.removeView(page)
        addView(page, size)
    }
}

enum class PageProblem { OFFLINE, NOT_SECURE, NO_HTTPS, CRASHED, OTHER }

/** One browser tab. The WebView is created the first time a page is needed. */
class Tab(private val host: Host, start: String = "", startTitle: String = "") {
    /** What a tab needs from the screen around it. */
    interface Host {
        val activity: androidx.activity.ComponentActivity
        fun leave(tab: Tab, what: Leave)
        fun download(tab: Tab, url: String, name: String, mime: String, size: Long)
        fun newTab(from: Tab): Tab
        fun close(tab: Tab)
        fun pickFiles(params: WebChromeClient.FileChooserParams, done: ValueCallback<Array<Uri>>): Boolean
        fun fullscreen(view: View?, callback: WebChromeClient.CustomViewCallback?)
        /** Where a page stays while it plays and another tab is on screen. */
        val shelf: Shelf
        fun visited(url: String, title: String)
        fun popupBlocked()
    }

    val id = nextId++
    var url by mutableStateOf(start); private set
    var title by mutableStateOf(startTitle); private set
    var icon by mutableStateOf<Bitmap?>(null); private set
    var progress by mutableFloatStateOf(1f); private set
    var canBack by mutableStateOf(false); private set
    var canForward by mutableStateOf(false); private set
    var problem by mutableStateOf<PageProblem?>(null); private set
    var blocked by mutableIntStateOf(0); private set
    val blockedHosts = mutableStateListOf<String>()
    val media = mutableStateListOf<FoundMedia>()
    var desktop by mutableStateOf(false); private set
    var web by mutableStateOf<WebView?>(null); private set

    val isHome get() = url.isEmpty()
    val secure get() = url.startsWith("https://")
    /** True when there's something here worth offering to save. */
    val hasVideo get() = !isHome && problem == null && (media.isNotEmpty() || MediaFinder.isVideoPage(url))

    /** Read from WebView's network threads, so kept apart from the Compose state. */
    @Volatile private var pageUrl = start
    private val seenMedia = ConcurrentHashMap.newKeySet<String>()
    private var saved: Bundle? = null
    private var startScript: ScriptHandler? = null
    private var cosmetics: Shields.Cosmetics? = null
    private var allowHttp = HashSet<String>()
    /** The counts already belong to the page about to start: its first requests can beat onPageStarted. */
    private var counted = false

    private val shields get() = host.activity.nira.shields
    private val settings get() = host.activity.nira.settings

    fun open(address: String) {
        val target = if (settings.httpsFirst && UrlTools.host(address) !in allowHttp) UrlTools.upgrade(address) else address
        val w = view() // first, so begin() can give it the site's rules
        begin(target)
        w.loadUrl(target)
    }

    /** Wakes a tab restored from last time or put to sleep to save memory. */
    fun wake() {
        if (isHome || web != null) return
        val state = saved
        saved = null
        if (state == null) return open(url)
        val w = view()
        begin(url)
        if (w.restoreState(state) == null) open(url)
    }

    fun sleep() {
        val w = web ?: return
        saved = Bundle().also { w.saveState(it) }
        drop()
    }

    fun home() { url = ""; pageUrl = ""; title = ""; problem = null; icon = null; drop(); saved = null; canBack = false; canForward = false }
    fun back() { problem = null; web?.goBack() }
    fun forward() { problem = null; web?.goForward() }
    fun reload() { val w = web; if (w == null || problem == PageProblem.CRASHED) { problem = null; open(url) } else { problem = null; forget(); counted = true; w.reload() } }
    fun stop() { web?.stopLoading() }
    fun find(text: String) { if (text.isEmpty()) web?.clearMatches() else web?.findAllAsync(text) }
    fun findNext(forward: Boolean) { web?.findNext(forward) }
    fun pauseMedia() { web?.evaluateJavascript(PageScripts.PAUSE_MEDIA, null) }
    fun playMedia() { web?.evaluateJavascript(PageScripts.PLAY_MEDIA, null) }

    /** What the open page itself knows about its video; null when that isn't enough. */
    suspend fun videoOnPage(): MediaInfo? {
        val page = url
        val id = PageInfo.videoId(page) ?: return null
        val answer = answer(PageInfo.script(id))
        return withContext(Dispatchers.Default) { PageInfo.read(answer, page, settings.subLang) }
    }

    private suspend fun answer(script: String): String? {
        val w = web ?: return null
        return withTimeoutOrNull(1500) { suspendCancellableCoroutine { c -> w.evaluateJavascript(script) { if (c.isActive) c.resume(it) } } }
    }

    private suspend fun ask(script: String) = runCatching { JSONObject(answer(script).orEmpty()) }.getOrNull()

    private fun song(o: JSONObject): Song? = o.optString("id").takeIf { Regex("[\\w-]{11}").matches(it) }?.let { id ->
        Song(id, if (o.isNull("list")) null else o.getString("list").takeIf { Regex("[\\w-]+").matches(it) })
    }

    /** The YouTube video that is playing here, and the milliseconds left of it. */
    suspend fun song(): Pair<Song, Long>? = if (!UrlTools.isYouTube(url)) null else ask(PageInfo.SONG)?.let { o -> song(o)?.let { it to o.getLong("left") } }

    suspend fun songAfter(it: Song): Song? {
        if (!UrlTools.isYouTube(url)) return null
        web?.evaluateJavascript(PageInfo.askNext(it.id, it.list, settings.whenOver), null)
        repeat(40) { delay(250); ask(PageInfo.ANSWER)?.let { o -> return song(o) } }
        return null
    }

    /** A page that opens by itself may only play without sound. Not when it takes over a song that is sounding. */
    fun playsAlone(on: Boolean) { web?.settings?.mediaPlaybackRequiresUserGesture = !on }

    fun unmute(on: Boolean = true) { web?.evaluateJavascript("(function(){var p=document.querySelector('#movie_player'),v=document.querySelector('video');if($on&&p&&p.unMute)p.unMute();if(v)v.muted=${!on}})()", null) }

    /** Tells the open page what to do at the end of a video. */
    fun tellWhenOver() { if (UrlTools.isYouTube(url)) web?.evaluateJavascript(PageInfo.whenOver(settings.whenOver), null) }
    /** The songs inside the open video; empty when nobody wrote down where they are. */
    suspend fun parts(): List<Part> {
        web?.evaluateJavascript(PageInfo.askParts(PageInfo.videoId(url) ?: return emptyList()), null)
        repeat(40) { delay(250); ask(PageInfo.PARTS)?.let { o -> return Parts.read(o) } }
        return emptyList()
    }
    /** Where the video is, in seconds, and whether a part of it is played over and over. */
    suspend fun part(): Pair<Double, Boolean>? = ask(PageInfo.PART)?.run { getDouble("at") to getBoolean("loop") }
    fun playPart(p: Part, loop: Boolean, move: Boolean = true) { web?.evaluateJavascript(PageInfo.playPart(PageInfo.videoId(url) ?: return, p.from, p.to, loop, move), null) }
    fun hush(on: Boolean, still: Boolean = false) { web?.evaluateJavascript(PageInfo.hush(on, still), null) }
    fun go(to: Song) { web?.evaluateJavascript(PageInfo.go(to.id, to.list), null) }
    /** The song is what is open, or what is just being opened. */
    suspend fun shows(song: Song) = PageInfo.videoId(url) == song.id || answer("location.href")?.trim('"')?.let(PageInfo::videoId) == song.id

    class Place(val at: Long, val paused: Boolean, val flows: Boolean)
    suspend fun place(): Place? = ask(PageInfo.PLACE)?.run { Place(getLong("at"), getBoolean("paused"), getBoolean("flows")) }

    fun playFrom(ms: Long) { web?.evaluateJavascript("(function(){var v=document.querySelector('video');if(v){v.currentTime=${ms / 1000.0};var p=v.play();if(p)p.catch(function(){})}})()", null) }

    fun askPlaying(answer: (Boolean) -> Unit) {
        val w = web ?: return answer(false)
        w.evaluateJavascript(PageScripts.IS_PLAYING) {
            // Players embedded from another site can't be asked, but the phone knows whether there is sound. YouTube's own is never in a frame, and the phone hears a song for some seconds after its end.
            answer(it == "2" || it == "1" && !UrlTools.isYouTube(url) && !PlaybackService.running && !PagePlayService.othersPlay(this) && host.activity.getSystemService(AudioManager::class.java).isMusicActive)
        }
    }

    private val inFront get() = host.activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)

    /** Another tab is on screen. */
    var away by mutableStateOf(false); private set
    val shelved get() = web?.parent is Shelf

    /** Another tab comes on screen. A page that plays goes on; it must not leave the window for a moment, or it would think it is hidden and stop. */
    fun leaveScreen() {
        away = true
        val w = web ?: return
        if (!settings.playOn) return pauseMedia()
        host.shelf.take(w)
        askPlaying { playing ->
            if (!away || web !== w) return@askPlaying
            if (playing || PagePlayService.carries(this)) PagePlayService.keep(host.activity, this) else { pauseMedia(); rest() }
        }
    }

    /** On screen again: the page looks after itself. */
    fun comeBack() {
        away = false
        if (PagePlayService.tab === this) PagePlayService.back(host.activity)
    }

    /** Tells the page it is out of sight, after having kept that from it. */
    fun rest() { if (away && shelved) host.shelf.removeView(web) else full?.hide() ?: (web as? PageView)?.hide() }

    /** The page's fullscreen video while it is on the screen. It then gets the news about the window instead of the page. */
    private var full: FullView? = null
        get() = field?.takeIf { it.isAttachedToWindow }

    /**
     * Pages stop their sound when they learn they are hidden. If one is playing when the app is left,
     * it isn't told, and [PagePlayService] keeps the app awake.
     */
    private inner class PageView(context: Context) : WebView(context) {
        override fun onWindowVisibilityChanged(visibility: Int) {
            if (web === this && full == null && leaving(visibility)) stayOrHide(this, ::hide) else super.onWindowVisibilityChanged(visibility)
        }

        /** Asked when a video leaves fullscreen, which can happen while the app is away: the page still isn't told. */
        override fun getWindowVisibility() = if (PagePlayService.tab === this@Tab) VISIBLE else super.getWindowVisibility()

        fun hide() { if (!inFront) super.onWindowVisibilityChanged(GONE) }
    }

    /** Around a fullscreen video, with the same rule. */
    private inner class FullView(private val page: WebView, video: View) : FrameLayout(host.activity) {
        init { setBackgroundColor(android.graphics.Color.BLACK); addView(video) }

        override fun dispatchWindowVisibilityChanged(visibility: Int) {
            if (web === page && leaving(visibility)) stayOrHide(page, ::hide) else super.dispatchWindowVisibilityChanged(visibility)
        }

        fun hide() { if (!inFront) super.dispatchWindowVisibilityChanged(GONE) }
    }

    /** Android hides the window a moment before it says that the activity stopped. */
    private fun leaving(visibility: Int) = visibility != View.VISIBLE && !inFront && settings.playOn

    private fun stayOrHide(page: WebView, hide: () -> Unit) = askPlaying { playing ->
        // Back already? Then there is nothing to do.
        if (inFront || web !== page) return@askPlaying
        if (playing || PagePlayService.carries(this)) PagePlayService.keep(host.activity, this) else hide()
    }

    fun beforeLeaving() {
        if (web != null && settings.playOn) askPlaying { if (it && !inFront) PagePlayService.keep(host.activity, this) }
    }

    fun acceptHttp() { allowHttp += UrlTools.host(url); val plain = "http://" + url.substringAfter("://"); begin(plain); view().loadUrl(plain) }

    fun showDesktop(on: Boolean) {
        desktop = on
        web?.settings?.let { agent(it) }
        reload()
    }

    fun destroy() = drop()

    private fun drop() {
        PagePlayService.stop(host.activity, this)
        if (full != null) host.fullscreen(null, null)
        full = null
        web?.run { stopLoading(); (parent as? ViewGroup)?.removeView(this); destroy() }
        web = null
        startScript = null
    }

    private fun view() = web ?: make().also { web = it }

    private fun forget() { blocked = 0; blockedHosts.clear(); media.clear(); seenMedia.clear() }

    /** Called on the main thread as soon as we know which page comes next. */
    private fun begin(next: String) {
        val siteChanged = UrlTools.host(next) != UrlTools.host(pageUrl)
        url = next
        pageUrl = next
        problem = null
        forget()
        counted = true
        web?.let { w ->
            CookieManager.getInstance().setAcceptThirdPartyCookies(w, !shields.enabledFor(next))
            if (siteChanged || startScript == null) prepareSite(w, next)
        }
    }

    /** Loads the site's own ad rules before its first line of code runs. */
    private fun prepareSite(w: WebView, next: String) {
        startScript?.remove()
        startScript = null
        cosmetics = shields.cosmetics(next)
        val script = cosmetics?.let { PageScripts.scriptlets(it, UrlTools.host(next)) } ?: return
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            startScript = WebViewCompat.addDocumentStartJavaScript(w, script, setOf("*"))
        }
    }

    private fun agent(s: WebSettings) {
        val normal = WebSettings.getDefaultUserAgent(host.activity).replace("; wv", "").replace(Regex("Version/\\d+\\.\\d+ "), "")
        s.userAgentString = if (desktop) normal.replace(Regex("\\(Linux; Android[^)]*\\)"), "(X11; Linux x86_64)").replace(" Mobile", "") else normal
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun make(): WebView = PageView(host.activity).apply {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            mediaPlaybackRequiresUserGesture = true
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) WebSettingsCompat.setAlgorithmicDarkeningAllowed(this, false)
            agent(this)
        }
        webViewClient = Client()
        webChromeClient = Chrome()
        setDownloadListener { link, _, disposition, mime, length ->
            val name = android.webkit.URLUtil.guessFileName(link, disposition, mime)
            // Answering "download" ends the page load, so the bar must not hang.
            this@Tab.progress = 1f
            host.download(this@Tab, link, name, mime.orEmpty(), length)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, !shields.enabledFor(url.orEmpty()))
    }

    private fun sync(w: WebView) { canBack = w.canGoBack(); canForward = w.canGoForward() }

    private fun noteBlocked(link: String) = host.activity.runOnUiThread {
        blocked++
        settings.blockedTotal++
        val h = UrlTools.host(link)
        if (h !in blockedHosts && blockedHosts.size < 60) blockedHosts += h
    }

    private fun noteMedia(link: String, page: String) {
        val found = MediaFinder.match(link, page) ?: return
        if (seenMedia.add(link.substringBefore('?'))) host.activity.runOnUiThread { if (page == pageUrl && media.size < 20) media += found }
    }

    private fun lookAtPage(w: WebView) {
        tellWhenOver()
        val page = pageUrl
        w.evaluateJavascript(PageScripts.LOOK) { answer ->
            val o = runCatching { JSONObject(answer) }.getOrNull() ?: return@evaluateJavascript
            o.optJSONArray("v")?.strings()?.forEach { noteMedia(it, page) }
            val c = cosmetics?.takeIf { !it.skipGeneric } ?: return@evaluateJavascript
            val classes = o.optJSONArray("c") ?: JSONArray()
            val ids = o.optJSONArray("i") ?: JSONArray()
            if (classes.length() + ids.length() > 0) PageScripts.hide(shields.generic(classes, ids, c.exceptions))?.let { w.evaluateJavascript(it, null) }
        }
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val link = request.url.toString()
            if (!request.isForMainFrame) return !UrlTools.isWeb(link) && !link.startsWith("about:")
            // A redirect right after a tap still counts as the tap's result only for ordinary pages.
            val tapped = request.hasGesture() && !request.isRedirect
            // Someone already reading a store's website may keep reading it.
            val what = LeaveRules.decide(link, tapped || UrlTools.isWeb(link) && LeaveRules.isStore(pageUrl))
            if (what is Leave.Web && what.url == link) {
                val better = if (settings.httpsFirst && UrlTools.host(link) !in allowHttp) UrlTools.upgrade(link) else link
                if (better != link) { open(better); return true }
                begin(link)
                return false
            }
            if (what is Leave.Web) open(what.url) else host.leave(this@Tab, what)
            return true
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val link = request.url.toString()
            if (request.isForMainFrame || !UrlTools.isWeb(link)) return null
            val page = pageUrl
            val kinds = RequestKind.guess(link, request.requestHeaders["Accept"], false)
            val verdict = shields.check(link, page, kinds)
            if (verdict == null) { noteMedia(link, page); return null }
            noteBlocked(link)
            return answer(verdict)
        }

        private fun answer(verdict: String): WebResourceResponse {
            val open = mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-store")
            if (verdict.startsWith("data:")) {
                val head = verdict.substring(5).substringBefore(',')
                val body = verdict.substringAfter(',')
                val bytes = if (head.endsWith(";base64")) Base64.decode(body, Base64.DEFAULT) else Uri.decode(body).toByteArray()
                return WebResourceResponse(head.substringBefore(';').ifEmpty { "text/plain" }, "utf-8", 200, "OK", open, ByteArrayInputStream(bytes))
            }
            return WebResourceResponse("text/plain", "utf-8", 403, "Blocked", open, ByteArrayInputStream(ByteArray(0)))
        }

        override fun onPageStarted(view: WebView, link: String, favicon: Bitmap?) {
            // An error page reports the address that failed; keep showing our own message for it.
            if (problem != null && link == url) return
            if (link != pageUrl) begin(link)
            url = link
            if (counted) counted = false else forget()
            icon = null
            progress = 0.05f
            cosmetics?.let { c ->
                PageScripts.scriptlets(c, UrlTools.host(link))?.let { view.evaluateJavascript(it, null) }
                PageScripts.hide(c.hide)?.let { view.evaluateJavascript(it, null) }
            }
            sync(view)
        }

        override fun onPageCommitVisible(view: WebView, link: String) = lookAtPage(view)

        override fun onPageFinished(view: WebView, link: String) {
            progress = 1f
            sync(view)
            if (problem != null) return
            lookAtPage(view)
            for (wait in longArrayOf(1500, 4000, 9000)) view.postDelayed({ if (web === view && url == link) lookAtPage(view) }, wait)
            if (UrlTools.isWeb(link)) host.visited(link, view.title.orEmpty())
        }

        /** Also fires when a site such as YouTube changes page without loading a new one. */
        override fun doUpdateVisitedHistory(view: WebView, link: String, isReload: Boolean) {
            if (link != url && UrlTools.isWeb(link) && problem == null) { url = link; pageUrl = link; media.clear(); seenMedia.clear() }
            sync(view)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            val failed = request.url.toString()
            url = failed
            val wasUpgraded = failed.startsWith("https://") && settings.httpsFirst
            problem = when (error.errorCode) {
                ERROR_HOST_LOOKUP -> PageProblem.OFFLINE
                ERROR_CONNECT, ERROR_FAILED_SSL_HANDSHAKE, ERROR_TIMEOUT -> if (wasUpgraded) PageProblem.NO_HTTPS else PageProblem.OFFLINE
                else -> PageProblem.OTHER
            }
            progress = 1f
        }

        /** Never "continue anyway": a bad certificate means someone may be listening in. */
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            if (UrlTools.host(error.url) == UrlTools.host(pageUrl)) { problem = PageProblem.NOT_SECURE; progress = 1f }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (web === view) { drop(); problem = PageProblem.CRASHED; progress = 1f }
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, value: Int) { progress = if (value >= 100) 1f else maxOf(0.05f, value / 100f) }
        override fun onReceivedTitle(view: WebView, text: String?) { if (problem == null) title = text.orEmpty() }
        override fun onReceivedIcon(view: WebView, bitmap: Bitmap?) { icon = bitmap }

        /** Pop-ups open only from a real tap; the rest are dropped. */
        override fun onCreateWindow(view: WebView, dialog: Boolean, tapped: Boolean, message: Message): Boolean {
            if (!tapped) { host.popupBlocked(); return false }
            val tab = host.newTab(this@Tab)
            (message.obj as WebView.WebViewTransport).webView = tab.view()
            message.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) = host.close(this@Tab)
        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            val around = FullView(web ?: return callback.onCustomViewHidden(), view)
            full = around
            host.fullscreen(around, callback)
        }
        override fun onHideCustomView() { full = null; host.fullscreen(null, null) }
        override fun onShowFileChooser(w: WebView, done: ValueCallback<Array<Uri>>, params: FileChooserParams) = host.pickFiles(params, done)

        // This app holds no camera, microphone or location access, so there is nothing to grant.
        override fun onPermissionRequest(request: PermissionRequest) = request.deny()
        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) = callback.invoke(origin, false, false)
        override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    }

    private companion object { var nextId = 1L }
}
