package app.nira.browser

import android.Manifest
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebStorage
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.nira.browser.download.DownloadService
import app.nira.browser.download.Kind
import app.nira.browser.download.MediaInfo
import app.nira.browser.play.PagePlayService
import app.nira.browser.ui.AboutScreen
import app.nira.browser.ui.LicencesScreen
import app.nira.browser.ui.AppState
import app.nira.browser.ui.dropPictures
import app.nira.browser.ui.Ask
import app.nira.browser.ui.Browse
import app.nira.browser.ui.DownloadsScreen
import app.nira.browser.ui.LibraryScreen
import app.nira.browser.ui.NiraTheme
import app.nira.browser.ui.Place
import app.nira.browser.ui.Question
import app.nira.browser.ui.SearchScreen
import app.nira.browser.ui.SettingsScreen
import app.nira.browser.ui.Sheets
import app.nira.browser.ui.TabsScreen
import app.nira.browser.ui.isDark
import app.nira.browser.ui.size
import app.nira.browser.web.Leave
import app.nira.browser.web.LeaveRules
import app.nira.browser.web.Shelf
import app.nira.browser.web.Tab
import app.nira.browser.web.UrlTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity(), Tab.Host {
    lateinit var state: AppState; private set
    override val activity get() = this

    override val shelf by lazy { Shelf(this).also { findViewById<ViewGroup>(android.R.id.content).addView(it, 0, ViewGroup.LayoutParams(-1, -1)) } }
    private var fullView by mutableStateOf<View?>(null)
    val isFull get() = fullView != null
    private var fullCallback: WebChromeClient.CustomViewCallback? = null
    private var fileDone: ValueCallback<Array<Uri>>? = null

    private val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        fileDone?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(it.resultCode, it.data))
        fileDone = null
    }
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private val askDefault = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {}

    private val askInstall = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (nira.appUpdate.allowed) updateApp() }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        state = AppState(nira, this)
        setContent { App() }
        if (saved == null) take(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); take(intent) }

    private fun take(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_VIEW -> intent.dataString?.takeIf { UrlTools.isWeb(it) }?.let { state.browse(); state.browser.add(it) }
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let { UrlTools.firstLink(it) }?.let { state.lookFor(it) } ?: state.say(R.string.paste_none)
            SHOW_DOWNLOADS -> state.go(Place.DOWNLOADS)
            SHOW_ABOUT -> state.go(Place.ABOUT)
        }
    }

    override fun onStart() { super.onStart(); nira.downloads.carryOn() }

    override fun onResume() { super.onResume(); state.browser.current.comeBack() }

    /** Android lets a player that starts out of sight speak only if its service began while the app could still be seen. */
    override fun onPause() { super.onPause(); state.browser.current.beforeLeaving() }

    override fun onStop() { super.onStop(); state.browser.save(); nira.settings.keep(); CookieManager.getInstance().flush() }

    /** Out of sight: give back what is quick to get again. Far down the list of recent apps: everything but the current page. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) dropPictures()
        if (level >= TRIM_MEMORY_BACKGROUND && ::state.isInitialized) state.browser.spare()
    }

    override fun onDestroy() {
        if (isFinishing && nira.settings.clearOnExit) clearData()
        state.browser.tabs.forEach { it.destroy() }
        super.onDestroy()
    }

    // ---------- Screen ----------

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Composable
    private fun App() {
        val dark = isDark(nira.settings.theme)
        LaunchedEffect(dark) {
            val clear = android.graphics.Color.TRANSPARENT
            val style = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
            enableEdgeToEdge(style, style)
        }
        NiraTheme(nira.settings.theme) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                val snack = remember { SnackbarHostState() }
                LaunchedEffect(Unit) { state.messages.collect { snack.currentSnackbarData?.dismiss(); snack.showSnackbar(getString(it)) } }
                Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
                    val tab = state.browser.current
                    // Unpack the video tool as soon as it looks useful, not when someone is waiting for it.
                    LaunchedEffect(tab.hasVideo) { if (tab.hasVideo) withContext(Dispatchers.IO) { runCatching { nira.media.prepare() } } }
                    BackHandler(!tab.isHome || state.finding) { if (state.finding) { state.finding = false; tab.find("") } else if (tab.canBack) tab.back() else tab.home() }
                    Browse(state)
                    BackHandler(state.place != Place.BROWSE) { state.back() }
                    when (state.place) {
                        Place.BROWSE -> Unit
                        Place.SEARCH -> SearchScreen(state)
                        Place.TABS -> TabsScreen(state)
                        Place.DOWNLOADS -> DownloadsScreen(state)
                        Place.LIBRARY -> LibraryScreen(state)
                        Place.SETTINGS -> SettingsScreen(state, ::askDefaultBrowser) { clearData(); state.browser.closeAll(); state.say(R.string.cleared) }
                        Place.ABOUT -> AboutScreen(state, ::updateApp)
                        Place.LICENCES -> LicencesScreen(state)
                    }
                    Sheets(state, ::save, ::share)
                    Questions()
                    SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = 72.dp))
                    BackHandler(isFull) { fullCallback?.onCustomViewHidden(); fullscreen(null, null) }
                }
            }
        }
    }

    @Composable
    private fun Questions() {
        val close = { state.question = null }
        when (val q = state.question) {
            null -> Unit
            is Question.LeaveApp -> Ask(stringResource(R.string.leave_title), stringResource(R.string.leave_body, q.site), stringResource(R.string.open), stringResource(R.string.stay), { close(); launchOutside(q.uri) }, close)
            is Question.Install -> Ask(stringResource(R.string.install_title), stringResource(R.string.install_body, q.site), stringResource(R.string.go_store), stringResource(R.string.stay), { close(); launchOutside(q.uri) }, close)
            is Question.AppFile -> Ask(stringResource(R.string.apk_title), stringResource(R.string.apk_body, q.site, q.name), stringResource(R.string.apk_keep), stringResource(R.string.apk_drop),
                { close(); start { nira.downloads.add(q.url, q.name, Kind.FILE, referer = q.page, total = q.size.coerceAtLeast(0), mime = DownloadService.APP_MIME) } }, close, danger = true)
            is Question.SaveFile -> Ask(stringResource(R.string.file_title), q.name + if (q.size > 0) "\n" + size(q.size) else "", stringResource(R.string.download), stringResource(R.string.cancel),
                { close(); start { nira.downloads.add(q.url, q.name, Kind.FILE, referer = q.page, total = q.size.coerceAtLeast(0), mime = q.mime) } }, close)
        }
    }

    // ---------- Actions ----------

    private fun save(m: MediaInfo, kind: Kind, height: Int, audio: String, bytes: Long, subs: String?) {
        state.closeSheet()
        start { nira.downloads.add(m.source, m.title, kind, m.thumb, height, audio, m.referer, bytes, subs = subs) }
    }

    private fun start(add: () -> Unit) {
        // Asked here, when it makes sense, and not at first launch. Downloads work either way.
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        add()
        state.say(R.string.download_started)
        if (state.place != Place.DOWNLOADS) state.go(Place.DOWNLOADS)
    }

    private fun share(url: String) = startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), null))

    private fun askDefaultBrowser() {
        val roles = getSystemService(RoleManager::class.java)
        if (roles.isRoleAvailable(RoleManager.ROLE_BROWSER) && !roles.isRoleHeld(RoleManager.ROLE_BROWSER)) askDefault.launch(roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER))
        else runCatching { startActivity(Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
    }

    private fun updateApp() {
        if (!nira.appUpdate.allowed) return askInstall.launch(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
        state.say(R.string.update_now)
        state.browser.save()
        nira.scope.launch(Dispatchers.IO) { runCatching { nira.appUpdate.install() }.onFailure { state.say(R.string.update_failed) } }
    }

    /** Only after a "yes". The page can name an address but never a hidden component of another app. */
    private fun launchOutside(uri: String) {
        try {
            val i = if (uri.startsWith("intent:", true)) Intent.parseUri(uri, Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, Uri.parse(uri))
            i.component = null
            i.selector = null
            i.flags = Intent.FLAG_ACTIVITY_NEW_TASK
            i.addCategory(Intent.CATEGORY_BROWSABLE)
            startActivity(i)
        } catch (e: ActivityNotFoundException) { state.say(R.string.no_app) } catch (e: java.net.URISyntaxException) { state.say(R.string.no_app) } catch (e: SecurityException) { state.say(R.string.no_app) }
    }

    private fun clearData() {
        nira.db.clearHistory()
        CookieManager.getInstance().removeAllCookies(null)
        WebStorage.getInstance().deleteAllData()
        android.webkit.WebView(this).run { clearCache(true); clearFormData(); destroy() }
        nira.settings.openTabs = ""
        nira.media.forget()
    }

    // ---------- Tab.Host ----------

    override fun leave(tab: Tab, what: Leave) = state.leave(tab, what)

    override fun download(tab: Tab, url: String, name: String, mime: String, size: Long) {
        val page = tab.url
        when {
            !UrlTools.isWeb(url) -> state.say(R.string.blob_file)
            LeaveRules.isAppFile(url, mime, name) -> state.question = Question.AppFile(UrlTools.host(page).ifEmpty { UrlTools.host(url) }, url, name, size, page)
            else -> state.question = Question.SaveFile(url, name, mime, size, page)
        }
    }

    override fun newTab(from: Tab) = state.browser.add(after = from)
    override fun close(tab: Tab) = state.browser.close(tab)
    override fun visited(url: String, title: String) { nira.db.visit(url, title) }
    override fun popupBlocked() = state.say(R.string.popup_blocked)

    override fun pickFiles(params: WebChromeClient.FileChooserParams, done: ValueCallback<Array<Uri>>): Boolean {
        fileDone?.onReceiveValue(null)
        fileDone = done
        return try { picker.launch(params.createIntent()); true } catch (e: ActivityNotFoundException) { fileDone = null; state.say(R.string.no_app); false }
    }

    override fun fullscreen(view: View?, callback: WebChromeClient.CustomViewCallback?) {
        // On screen at once, not with the next frame: until then the page would think it is hidden, and may pause.
        val screen = findViewById<ViewGroup>(android.R.id.content)
        fullView?.let(screen::removeView)
        view?.let { screen.addView(it, ViewGroup.LayoutParams(-1, -1)) }
        fullView = view
        fullCallback = callback
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        if (view != null) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            bars.show(WindowInsetsCompat.Type.systemBars())
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    companion object {
        const val SHOW_DOWNLOADS = "app.nira.browser.SHOW_DOWNLOADS"
        const val SHOW_ABOUT = "app.nira.browser.SHOW_ABOUT"
    }
}
