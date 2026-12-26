package app.nira.browser.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.Button
import androidx.lifecycle.compose.LifecycleResumeEffect
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPasteGo
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.nira.browser.BuildConfig
import app.nira.browser.PlayerActivity
import app.nira.browser.R
import app.nira.browser.data.Search
import app.nira.browser.data.Settings
import app.nira.browser.data.ThemeChoice
import app.nira.browser.data.WhenOver
import app.nira.browser.download.DownloadService
import app.nira.browser.download.Job
import app.nira.browser.download.JobState
import app.nira.browser.download.Kind
import app.nira.browser.download.Trouble
import app.nira.browser.update.UpdateJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------- Downloads ----------

@Composable
fun DownloadsScreen(state: AppState) = Screen {
    val context = LocalContext.current
    val jobs by state.app.downloads.jobs.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf<Kind?>(null) }
    var doomed by remember { mutableStateOf<Job?>(null) }
    var toList by remember { mutableStateOf<Job?>(null) }
    var lists by rememberSaveable { mutableStateOf(false) }
    var list by rememberSaveable { mutableStateOf<Long?>(null) }
    val back: () -> Unit = { if (list != null) list = null else state.back() }
    BackHandler(list != null) { list = null }
    Bar(stringResource(R.string.downloads), back) {
        IconAct(Icons.Rounded.ContentPasteGo, R.string.paste_link) { clipLink(context)?.let { state.lookFor(it) } ?: state.say(R.string.paste_none) }
    }
    if (jobs.isEmpty()) { Empty(Icons.Rounded.Download, stringResource(R.string.no_downloads), stringResource(R.string.no_downloads_hint)); return@Screen }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        listOf(null to R.string.all, Kind.VIDEO to R.string.video, Kind.AUDIO to R.string.audio, Kind.FILE to R.string.files).forEach { (k, label) ->
            FilterChip(!lists && filter == k, { filter = k; lists = false; list = null }, { Text(stringResource(label)) })
            // Second, so that it is in sight on a narrow phone.
            if (k == null) FilterChip(lists, { lists = true; list = null }, { Text(stringResource(R.string.playlists)) }, Modifier.testTag("playlists"))
        }
    }
    if (lists) { list.let { if (it == null) PlaylistList(state, jobs) { l -> list = l } else PlaylistPage(state, jobs, it) { list = null } }; return@Screen }
    LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)) {
        items(jobs.filter { filter == null || it.kind == filter }, key = { it.id }) { job -> JobRow(state, job, Modifier.animateItem(), onOpen = null, onRemove = { if (job.state == JobState.DONE) doomed = job else state.app.downloads.remove(job.id, false) }) { close ->
                if (job.state == JobState.DONE && job.kind != Kind.FILE) DropdownMenuItem({ Text(stringResource(R.string.add_playlist)) }, { close(); toList = job })
            }
        }
    }
    toList?.let { AddToPlaylist(state, it) { toList = null } }
    doomed?.let { job ->
        Ask(stringResource(R.string.delete_title), stringResource(R.string.delete_body), stringResource(R.string.delete), stringResource(R.string.cancel),
            { state.app.downloads.remove(job.id, true); doomed = null }, { doomed = null }, danger = true)
    }
}

@Composable
fun JobRow(state: AppState, job: Job, modifier: Modifier, onOpen: (() -> Unit)?, onRemove: (() -> Unit)?, menuItems: @Composable (close: () -> Unit) -> Unit = {}) {
    val context = LocalContext.current
    val downloads = state.app.downloads
    var menu by remember { mutableStateOf(false) }
    val fallback = when (job.kind) { Kind.VIDEO -> Icons.Rounded.Movie; Kind.AUDIO -> Icons.Rounded.MusicNote; Kind.FILE -> Icons.AutoMirrored.Rounded.InsertDriveFile }
    Row(
        modifier.fillMaxWidth().clickable(job.state == JobState.DONE) { if (onOpen != null) onOpen() else if (!openJob(context, state.browser.current, job)) state.say(R.string.no_app) }
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp).testTag("job"),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Picture(job.uri.takeIf { job.kind == Kind.VIDEO } ?: job.thumb, Modifier.width(108.dp).aspectRatio(16 / 9f).clip(MaterialTheme.shapes.small), fallback)
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            Text(job.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            if (job.state == JobState.RUNNING || job.state == JobState.PAUSED) {
                val f = job.fraction
                if (f == null || job.finishing) LinearProgressIndicator(Modifier.fillMaxWidth(), MaterialTheme.colorScheme.tertiary)
                else LinearProgressIndicator({ f }, Modifier.fillMaxWidth(), MaterialTheme.colorScheme.tertiary)
            }
            val failed = job.state == JobState.FAILED
            Text(status(job), style = MaterialTheme.typography.bodyMedium, color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        when (job.state) {
            JobState.QUEUED, JobState.RUNNING -> IconAct(Icons.Rounded.Pause, R.string.pause) { downloads.pause(job.id) }
            JobState.PAUSED -> IconAct(Icons.Rounded.PlayArrow, R.string.resume) { downloads.resume(job.id) }
            JobState.FAILED -> IconAct(Icons.Rounded.Refresh, R.string.retry) { downloads.resume(job.id) }
            JobState.DONE -> Unit
        }
        Box {
            IconAct(Icons.Rounded.MoreVert, R.string.more) { menu = true }
            DropdownMenu(menu, { menu = false }) {
                menuItems { menu = false }
                if (job.state == JobState.DONE) {
                    DropdownMenuItem({ Text(stringResource(R.string.share)) }, { menu = false; shareFile(context, job) })
                }
                if (job.kind != Kind.FILE) DropdownMenuItem({ Text(stringResource(R.string.open) + ": " + app.nira.browser.web.UrlTools.host(job.source)) }, { menu = false; state.browser.add(job.referer ?: job.source, after = state.browser.current); state.browse() })
                if (onRemove != null) DropdownMenuItem({ Text(stringResource(if (job.state == JobState.DONE) R.string.delete else R.string.remove)) }, { menu = false; onRemove() })
            }
        }
    }
}

@Composable
private fun status(job: Job): String {
    val c = LocalContext.current
    val amount = if (job.total > 0) "${c.size(job.done)} / ${c.size(job.total)}" else if (job.done > 0) c.size(job.done) else null
    return when (job.state) {
        JobState.QUEUED -> stringResource(R.string.state_queued)
        JobState.RUNNING -> if (job.done == 0L) stringResource(R.string.preparing) else if (job.finishing) stringResource(R.string.finishing) else listOfNotNull(amount, job.speed.takeIf { it > 0 }?.let { c.size(it) + "/s" }).joinToString(" · ").ifEmpty { stringResource(R.string.preparing) }
        JobState.PAUSED -> if (job.error == DownloadService.WIFI) stringResource(R.string.state_wifi) else listOfNotNull(stringResource(R.string.state_paused), amount).joinToString(" · ")
        JobState.DONE -> c.size(job.total) + " · " + ago(job.at) + job.subs?.let { " · " + stringResource(R.string.subs_in, it.removePrefix("auto:").split(',').joinToString(", ", transform = ::language)) }.orEmpty()
        JobState.FAILED -> stringResource((Trouble.entries.firstOrNull { it.name == job.error } ?: Trouble.OTHER).text())
    }
}

private fun openJob(context: Context, page: app.nira.browser.web.Tab, job: Job): Boolean {
    if (job.kind != Kind.FILE) { page.pauseMedia(); PlayerActivity.play(context, job); return true }
    // Kept app files are never opened from here: that would start an install.
    if (job.mime == DownloadService.APP_MIME) return false
    return try {
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(job.uri), job.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); true
    } catch (e: ActivityNotFoundException) { false }
}

private fun shareFile(context: Context, job: Job) = context.startActivity(
    Intent.createChooser(Intent(Intent.ACTION_SEND).setType(job.mime).putExtra(Intent.EXTRA_STREAM, Uri.parse(job.uri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null),
)

// ---------- Bookmarks and history ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(state: AppState) = Screen {
    val db = state.app.db
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var version by remember { mutableIntStateOf(0) }
    var asking by remember { mutableStateOf(false) }
    val pages by produceState(emptyList<app.nira.browser.data.Page>(), tab, version) { value = withContext(Dispatchers.IO) { if (tab == 0) db.bookmarks() else db.history() } }
    Bar(stringResource(R.string.library), { state.back() }) { if (tab == 1 && pages.isNotEmpty()) TextButton({ asking = true }) { Text(stringResource(R.string.clear)) } }
    PrimaryTabRow(tab, containerColor = MaterialTheme.colorScheme.background) {
        Tab(tab == 0, { tab = 0 }, text = { Text(stringResource(R.string.bookmarks)) })
        Tab(tab == 1, { tab = 1 }, text = { Text(stringResource(R.string.history)) })
    }
    if (pages.isEmpty()) Empty(if (tab == 0) Icons.Rounded.BookmarkBorder else Icons.Rounded.History, stringResource(if (tab == 0) R.string.no_bookmarks else R.string.no_history))
    else LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
        items(pages, key = { it.url }) { p ->
            PageRow(p, if (tab == 0) Icons.Rounded.Bookmark else Icons.Rounded.History, end = {
                IconAct(Icons.Rounded.Close, R.string.remove) { if (tab == 0) db.unbookmark(p.url) else db.removeHistory(p.url); version++ }
            }) { state.open(p.url) }
        }
    }
    if (asking) Ask(stringResource(R.string.clear_history_title), stringResource(R.string.clear_history), stringResource(R.string.clear), stringResource(R.string.cancel), { db.clearHistory(); version++; asking = false }, { asking = false }, danger = true)
}

// ---------- Settings ----------

@Composable
fun SettingsScreen(state: AppState, onDefault: () -> Unit, onClear: () -> Unit) = Screen {
    val s = state.app.settings
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<Int?>(null) }
    var pick by remember { mutableIntStateOf(0) }
    val tool by produceState("", busy) { if (busy == null) value = withContext(Dispatchers.IO) { state.app.media.version() } }

    fun run(which: Int, work: () -> Boolean) {
        if (busy != null) return
        busy = which
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching(work).onFailure { android.util.Log.w("Nira", "update", it) } }
            busy = null
            state.say(result.fold({ if (it) R.string.updated else R.string.up_to_date }, { R.string.update_failed }))
        }
    }

    Bar(stringResource(R.string.settings), { state.back() })
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        Section(R.string.s_browsing)
        Row1(Icons.Rounded.Search, stringResource(R.string.s_search), note = s.search.label, onClick = { pick = 1 })
        Row1(Icons.Rounded.DarkMode, stringResource(R.string.s_theme), note = stringResource(s.theme.label()), onClick = { pick = 2 })
        Row1(Icons.Rounded.OpenInBrowser, stringResource(R.string.s_default), onClick = onDefault)
        Toggle(Icons.Rounded.Headphones, R.string.s_play, R.string.s_play_b, s.playOn) { s.playOn = it }
        Row1(Icons.Rounded.SkipNext, stringResource(R.string.s_over), Modifier.testTag("whenOver"), note = stringResource(s.whenOver.label()), onClick = { pick = 5 })
        Section(R.string.s_protection)
        Toggle(Icons.Rounded.Shield, R.string.s_shields, R.string.s_shields_b, s.shieldsOn) { s.shieldsOn = it }
        Toggle(Icons.Rounded.Lock, R.string.s_https, R.string.s_https_b, s.httpsFirst) { s.httpsFirst = it }
        val lists = if (busy == 1) stringResource(R.string.working) else if (s.shieldsUpdatedAt == 0L) stringResource(R.string.s_lists_never)
        else stringResource(R.string.s_lists_at, DateUtils.getRelativeTimeSpanString(s.shieldsUpdatedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS))
        Row1(Icons.Rounded.Block, stringResource(R.string.s_lists), note = lists, enabled = busy == null, onClick = { run(1) { state.app.shields.update(); true } })
        Section(R.string.s_downloads)
        Row1(Icons.Rounded.Subtitles, stringResource(R.string.s_sub), Modifier.testTag("subDefault"), note = language(s.subLang), onClick = { pick = 4 })
        Row1(Icons.Rounded.Speed, stringResource(R.string.s_links), Modifier.testTag("connections"), note = stringResource(R.string.s_links_b, s.connections), onClick = { pick = 6 })
        Toggle(Icons.Rounded.Wifi, R.string.s_wifi, R.string.s_wifi_b, s.wifiOnly) { s.wifiOnly = it }
        Toggle(Icons.AutoMirrored.Rounded.Login, R.string.s_login, R.string.s_login_b, s.useSiteLogin) { s.useSiteLogin = it }
        Row1(Icons.Rounded.Sync, stringResource(R.string.s_tool), note = if (busy == 2) stringResource(R.string.working) else stringResource(R.string.s_tool_b, tool), enabled = busy == null, onClick = { run(2) { state.app.media.update() } })
        Section(R.string.s_updates)
        Toggle(Icons.Rounded.Autorenew, R.string.s_auto, R.string.s_auto_b, s.autoUpdate) { s.autoUpdate = it; UpdateJob.schedule(state.app) }
        Section(R.string.s_privacy)
        Row1(Icons.Rounded.CleaningServices, stringResource(R.string.s_clear), note = stringResource(R.string.s_clear_b), onClick = { pick = 3 })
        Toggle(Icons.Rounded.Close, R.string.s_exit, R.string.s_exit_b, s.clearOnExit) { s.clearOnExit = it }
    }
    when (pick) {
        1 -> Choice(R.string.s_search, Search.entries.map { it to it.label }, s.search, { s.search = it; pick = 0 }) { pick = 0 }
        2 -> Choice(R.string.s_theme, ThemeChoice.entries.map { it to stringResource(it.label()) }, s.theme, { s.theme = it; pick = 0 }) { pick = 0 }
        4 -> Choice(R.string.s_sub, SUB_LANGUAGES.map { it to language(it) }, s.subLang, { s.subLang = it; pick = 0 }) { pick = 0 }
        5 -> Choice(R.string.s_over, WhenOver.entries.map { it to stringResource(it.label()) }, s.whenOver, { s.whenOver = it; state.browser.tabs.forEach { t -> t.tellWhenOver() }; pick = 0 }) { pick = 0 }
        6 -> Choice(R.string.s_links, (1..Settings.MOST_CONNECTIONS).map { it to if (it == 8) stringResource(R.string.s_links_8) else "$it" }, s.connections, { s.connections = it; pick = 0 }) { pick = 0 }
        3 -> Ask(stringResource(R.string.s_clear_title), stringResource(R.string.s_clear_body), stringResource(R.string.clear), stringResource(R.string.cancel), { pick = 0; onClear() }, { pick = 0 }, danger = true)
    }
}

private val SUB_LANGUAGES = listOf("th", "en", "zh", "ja", "ko", "lo", "my", "km", "vi", "ms", "id", "hi", "ar", "ru", "de", "fr", "es", "pt")

private fun ago(time: Long) = DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)

/** One line that says how this copy of Nira is doing. */
@Composable
fun updateStatus(state: AppState): String {
    val new = state.app.appUpdate.waiting
    return when {
        new != null -> stringResource(R.string.update_ready, new)
        state.app.settings.appCheckedAt == 0L -> stringResource(R.string.a_version, BuildConfig.VERSION_NAME)
        else -> stringResource(R.string.a_newest, BuildConfig.VERSION_NAME)
    }
}

@Composable
fun AboutScreen(state: AppState, onInstall: () -> Unit) = Screen {
    val s = state.app.settings
    val update = state.app.appUpdate
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(update.allowed) }
    LifecycleResumeEffect(Unit) { allowed = update.allowed; onPauseOrDispose {} }
    val tool by produceState("") { value = withContext(Dispatchers.IO) { state.app.media.version() } }
    val new = update.waiting

    fun check(then: () -> Unit) {
        if (busy) return
        busy = true
        failed = false
        scope.launch {
            failed = withContext(Dispatchers.IO) { runCatching { update.check() }.onFailure { android.util.Log.w("Nira", "update", it) }.isFailure }
            busy = false
            if (update.ready != null) then()
        }
    }

    Bar(stringResource(R.string.s_about), { state.back() })
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
            Text(stringResource(R.string.app_name), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.headlineLarge)
            Text(stringResource(R.string.a_version, BuildConfig.VERSION_NAME), Modifier.testTag("version"), style = MaterialTheme.typography.titleMedium)
            val status = when {
                busy -> stringResource(R.string.a_checking)
                failed -> stringResource(R.string.update_failed)
                new != null -> stringResource(R.string.update_ready, new)
                s.appCheckedAt == 0L -> stringResource(R.string.a_never)
                else -> stringResource(R.string.up_to_date)
            }
            Text(status, Modifier.testTag("updateStatus"), if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
            if (update.possible) Button({ if (update.ready != null) onInstall() else check { if (new != null) onInstall() } }, Modifier.padding(top = 8.dp).heightIn(min = 52.dp).testTag("appUpdate"), enabled = !busy) {
                Text(stringResource(if (new != null) R.string.a_install else R.string.a_check), style = MaterialTheme.typography.titleMedium)
            }
        }
        if (s.appCheckedAt > 0) Row1(Icons.Rounded.SystemUpdate, stringResource(R.string.a_app), note = stringResource(R.string.a_checked, ago(s.appCheckedAt)), enabled = false, onClick = {})
        // Without these two, new versions wait for a tap.
        val alone = when { !s.autoUpdate -> R.string.a_auto_off; !allowed -> R.string.a_auto_ask; else -> R.string.a_auto_on }
        Row1(Icons.Rounded.Autorenew, stringResource(R.string.s_auto), note = stringResource(alone), enabled = alone != R.string.a_auto_on, onClick = {
            if (!s.autoUpdate) { s.autoUpdate = true; UpdateJob.schedule(state.app) }
            if (!allowed) state.app.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + state.app.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        })
        Row1(Icons.Rounded.Sync, stringResource(R.string.s_tool), note = listOfNotNull("yt-dlp $tool", s.toolCheckedAt.takeIf { it > 0 }?.let { stringResource(R.string.a_checked, ago(it)) }).joinToString("\n"), enabled = false, onClick = {})
        Row1(Icons.Rounded.Block, stringResource(R.string.s_lists), note = if (s.shieldsUpdatedAt == 0L) stringResource(R.string.s_lists_never) else stringResource(R.string.s_lists_at, ago(s.shieldsUpdatedAt)), enabled = false, onClick = {})
        Row1(Icons.Rounded.Info, stringResource(R.string.a_open), Modifier.testTag("licences"), note = stringResource(R.string.a_gpl), onClick = { state.go(Place.LICENCES) })
    }
}

/** The parts Nira is made of, their licences and where the source is: whoever has the app is owed these. */
@Composable
fun LicencesScreen(state: AppState) = Screen {
    val parts by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) { state.app.assets.open("licences.txt").bufferedReader().readText().trim().split("\n\n") }
    }
    Bar(stringResource(R.string.a_open), { state.back() })
    LazyColumn(Modifier.testTag("licenceText"), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { TextButton({ state.open("https://github.com/SantiKami/nira") }, Modifier.testTag("source")) { Text(stringResource(R.string.a_source)) } }
        items(parts) { Text(it.trim('\n'), style = MaterialTheme.typography.bodySmall) }
    }
}

private fun WhenOver.label() = when (this) { WhenOver.SUGGESTED -> R.string.over_suggested; WhenOver.STOP -> R.string.over_stop; WhenOver.AGAIN -> R.string.over_again }
private fun ThemeChoice.label() = when (this) { ThemeChoice.SYSTEM -> R.string.theme_system; ThemeChoice.LIGHT -> R.string.theme_light; ThemeChoice.DARK -> R.string.theme_dark }

@Composable
private fun Section(title: Int) = Text(stringResource(title), Modifier.padding(start = 20.dp, top = 22.dp, bottom = 4.dp).semantics { heading() }, MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)

@Composable
private fun Toggle(icon: androidx.compose.ui.graphics.vector.ImageVector, title: Int, note: Int, on: Boolean, change: (Boolean) -> Unit) =
    Row1(icon, stringResource(title), note = stringResource(note), onClick = { change(!on) }) { Switch(on, change) }

@Composable
private fun <T> Choice(title: Int, options: List<Pair<T, String>>, now: T, onPick: (T) -> Unit, onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose, title = { Text(stringResource(title), style = MaterialTheme.typography.titleLarge) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            options.forEach { (value, label) ->
                Row(Modifier.fillMaxWidth().clickable { onPick(value) }.heightIn(min = 50.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { RadioButton(value == now, null); Text(label, style = MaterialTheme.typography.bodyLarge) }
            }
        }
    },
    confirmButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
)
