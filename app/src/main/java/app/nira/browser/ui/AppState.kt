package app.nira.browser.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.nira.browser.NiraApp
import app.nira.browser.R
import app.nira.browser.download.MediaInfo
import app.nira.browser.download.Trouble
import app.nira.browser.web.Browser
import app.nira.browser.web.FoundMedia
import app.nira.browser.web.Leave
import app.nira.browser.web.Tab
import app.nira.browser.web.UrlTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Place { BROWSE, SEARCH, TABS, DOWNLOADS, LIBRARY, SETTINGS, ABOUT, LICENCES }
enum class Sheet { SHIELDS, MENU, MEDIA, PARTS }

sealed interface Question {
    data class LeaveApp(val site: String, val uri: String) : Question
    data class Install(val site: String, val uri: String) : Question
    data class AppFile(val site: String, val url: String, val name: String, val size: Long, val page: String) : Question
    data class SaveFile(val url: String, val name: String, val mime: String, val size: Long, val page: String) : Question
}

sealed interface Lookup {
    data object Working : Lookup
    data class Ready(val items: List<MediaInfo>) : Lookup
    data class Failed(val why: Trouble) : Lookup
}

/** What is on screen. Lives as long as the activity. */
class AppState(val app: NiraApp, host: Tab.Host) {
    val browser = Browser(host, app.settings)
    private val trail = mutableStateListOf(Place.BROWSE)
    val place get() = trail.last()
    var sheet by mutableStateOf<Sheet?>(null)
    var question by mutableStateOf<Question?>(null)
    var finding by mutableStateOf(false)
    val messages = MutableSharedFlow<Int>(extraBufferCapacity = 4)

    var lookup by mutableStateOf<Lookup>(Lookup.Working); private set
    private var lookupJob: Job? = null
    private var lookupTab: Tab? = null
    private var lookupArgs: Triple<String, List<FoundMedia>, String>? = null

    fun go(to: Place) { sheet = null; if (place != to) trail += to }
    fun back(): Boolean = (trail.size > 1).also { if (it) trail.removeAt(trail.lastIndex) }
    fun browse() { sheet = null; while (trail.size > 1) trail.removeAt(trail.lastIndex) }
    fun say(message: Int) { messages.tryEmit(message) }

    fun open(input: String) {
        browse()
        browser.current.open(UrlTools.fromInput(input, app.settings.search.template))
    }

    /** The page itself first, if it is open in [tab]: that is instant. Then yt-dlp; a video address seen while the page loaded is the fallback. */
    fun lookFor(url: String, found: List<FoundMedia> = emptyList(), title: String = "", tab: Tab? = null) {
        lookupArgs = Triple(url, found, title)
        lookupTab = tab
        sheet = Sheet.MEDIA
        lookup = Lookup.Working
        lookupJob?.cancel()
        lookupJob = app.scope.launch {
            val onPage = withContext(Dispatchers.Main) { tab?.takeIf { it.url == url }?.videoOnPage() }
            val result = if (onPage != null) Lookup.Ready(listOf(onPage)) else withContext(Dispatchers.IO) {
                var first: Throwable? = null
                val order = listOf("m3u8", "mpd", "mp4", "webm")
                val tries = listOf(url to null) + found.sortedBy { f -> order.indexOf(f.kind).let { if (it < 0) 9 else it } }.take(4).map { it.url to it.page }
                for ((link, referer) in tries) {
                    try {
                        val items = app.media.look(link, referer)
                        return@withContext Lookup.Ready(if (referer != null && title.isNotBlank()) items.map { it.copy(title = title) } else items)
                    } catch (e: Exception) {
                        android.util.Log.w("Nira", "look: ${e.message?.take(400)}")
                        if (first == null) first = e
                    }
                }
                Lookup.Failed(Trouble.from(first?.message))
            }
            withContext(Dispatchers.Main) { lookup = result }
            // The page knows the choices but not the addresses. Asked for while someone is choosing, they are there when the button is pressed.
            (result as? Lookup.Ready)?.items?.singleOrNull()?.let { app.scope.launch(Dispatchers.IO) { runCatching { app.media.getReady(it.source, it.referer) } } }
        }
    }

    fun lookAgain() { lookupArgs?.let { lookFor(it.first, it.second, it.third, lookupTab) } }
    fun closeSheet() { if (sheet == Sheet.MEDIA) lookupJob?.cancel(); sheet = null }

    fun leave(tab: Tab, what: Leave) {
        val site = UrlTools.host(tab.url).ifEmpty { "?" }
        when (what) {
            is Leave.OpenApp -> question = Question.LeaveApp(site, what.uri)
            is Leave.InstallPage -> question = Question.Install(site, what.uri)
            Leave.Ignore -> say(R.string.redirect_blocked)
            is Leave.Web -> tab.open(what.url)
        }
    }
}
