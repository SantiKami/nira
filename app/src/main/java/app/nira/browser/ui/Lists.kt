package app.nira.browser.ui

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
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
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
import app.nira.browser.data.ThemeChoice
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
    Bar(stringResource(R.string.downloads), { state.back() }) {
        IconAct(Icons.Rounded.ContentPasteGo, R.string.paste_link) { clipLink(context)?.let { state.lookFor(it) } ?: state.say(R.string.paste_none) }
    }
    if (jobs.isEmpty()) { Empty(Icons.Rounded.Download, stringResource(R.string.no_downloads), stringResource(R.string.no_downloads_hint)); return@Screen }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        listOf(null to R.string.all, Kind.VIDEO to R.string.video, Kind.AUDIO to R.string.audio, Kind.FILE to R.string.files).forEach { (k, label) ->
            FilterChip(filter == k, { filter = k }, { Text(stringResource(label)) })
        }
    }
    LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)) {
        items(jobs.filter { filter == null || it.kind == filter }, key = { it.id }) { job -> JobRow(state, job, Modifier.animateItem()) { if (job.state == JobState.DONE) doomed = job else state.app.downloads.remove(job.id, false) } }
    }
    doomed?.let { job ->
        Ask(stringResource(R.string.delete_title), stringResource(R.string.delete_body), stringResource(R.string.delete), stringResource(R.string.cancel),
            { state.app.downloads.remove(job.id, true); doomed = null }, { doomed = null }, danger = true)
    }
}

@Composable
private fun JobRow(state: AppState, job: Job, modifier: Modifier, onRemove: () -> Unit) {
    val context = LocalContext.current
    val downloads = state.app.downloads
    var menu by remember { mutableStateOf(false) }
    val fallback = when (job.kind) { Kind.VIDEO -> Icons.Rounded.Movie; Kind.AUDIO -> Icons.Rounded.MusicNote; Kind.FILE -> Icons.AutoMirrored.Rounded.InsertDriveFile }
    Row(
        modifier.fillMaxWidth().clickable(job.state == JobState.DONE) { if (!openJob(context, state.browser.current, job)) state.say(R.string.no_app) }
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
                if (job.state == JobState.DONE) {
                    DropdownMenuItem({ Text(stringResource(R.string.share)) }, { menu = false; shareFile(context, job) })
                }
                if (job.kind != Kind.FILE) DropdownMenuItem({ Text(stringResource(R.string.open) + ": " + app.nira.browser.web.UrlTools.host(job.source)) }, { menu = false; state.browser.add(job.referer ?: job.source, after = state.browser.current); state.browse() })
                DropdownMenuItem({ Text(stringResource(if (job.state == JobState.DONE) R.string.delete else R.string.remove)) }, { menu = false; onRemove() })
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
        JobState.DONE -> c.size(job.total) + " · " + DateUtils.getRelativeTimeSpanString(job.at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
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
fun SettingsScreen(state: AppState, onDefault: () -> Unit, onUpdate: () -> Unit, onClear: () -> Unit) = Screen {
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
        Section(R.string.s_protection)
        Toggle(Icons.Rounded.Shield, R.string.s_shields, R.string.s_shields_b, s.shieldsOn) { s.shieldsOn = it }
        Toggle(Icons.Rounded.Lock, R.string.s_https, R.string.s_https_b, s.httpsFirst) { s.httpsFirst = it }
        val lists = if (busy == 1) stringResource(R.string.working) else if (s.shieldsUpdatedAt == 0L) stringResource(R.string.s_lists_never)
        else stringResource(R.string.s_lists_at, DateUtils.getRelativeTimeSpanString(s.shieldsUpdatedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS))
        Row1(Icons.Rounded.Block, stringResource(R.string.s_lists), note = lists, enabled = busy == null, onClick = { run(1) { state.app.shields.update(); true } })
        Section(R.string.s_downloads)
        Toggle(Icons.Rounded.Wifi, R.string.s_wifi, R.string.s_wifi_b, s.wifiOnly) { s.wifiOnly = it }
        Toggle(Icons.Rounded.Login, R.string.s_login, R.string.s_login_b, s.useSiteLogin) { s.useSiteLogin = it }
        Row1(Icons.Rounded.Sync, stringResource(R.string.s_tool), note = if (busy == 2) stringResource(R.string.working) else stringResource(R.string.s_tool_b, tool), enabled = busy == null, onClick = { run(2) { state.app.media.update() } })
        Section(R.string.s_updates)
        Toggle(Icons.Rounded.Autorenew, R.string.s_auto, R.string.s_auto_b, s.autoUpdate) { s.autoUpdate = it; UpdateJob.schedule(state.app) }
        val update = state.app.appUpdate
        if (update.possible) {
            val new = update.ready
            val note = if (busy == 3) stringResource(R.string.working) else if (new != null) listOf(stringResource(R.string.update_tap), new.notes).filter { it.isNotEmpty() }.joinToString("\n") else stringResource(R.string.s_version, BuildConfig.VERSION_NAME)
            Row1(Icons.Rounded.SystemUpdate, if (new != null) stringResource(R.string.update_ready, new.name) else stringResource(R.string.s_app), Modifier.testTag("appUpdate"), note = note, enabled = busy == null, onClick = {
                if (new != null) onUpdate() else run(3) { update.check() != null }
            })
        }
        Section(R.string.s_privacy)
        Row1(Icons.Rounded.CleaningServices, stringResource(R.string.s_clear), note = stringResource(R.string.s_clear_b), onClick = { pick = 3 })
        Toggle(Icons.Rounded.Close, R.string.s_exit, R.string.s_exit_b, s.clearOnExit) { s.clearOnExit = it }
        Section(R.string.s_about)
        Row1(Icons.Rounded.Info, stringResource(R.string.app_name), note = stringResource(R.string.s_licences, BuildConfig.VERSION_NAME), enabled = false, onClick = {})
    }
    when (pick) {
        1 -> Choice(R.string.s_search, Search.entries.map { it to it.label }, s.search, { s.search = it; pick = 0 }) { pick = 0 }
        2 -> Choice(R.string.s_theme, ThemeChoice.entries.map { it to stringResource(it.label()) }, s.theme, { s.theme = it; pick = 0 }) { pick = 0 }
        3 -> Ask(stringResource(R.string.s_clear_title), stringResource(R.string.s_clear_body), stringResource(R.string.clear), stringResource(R.string.cancel), { pick = 0; onClear() }, { pick = 0 }, danger = true)
    }
}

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
        Column {
            options.forEach { (value, label) ->
                Row(Modifier.fillMaxWidth().clickable { onPick(value) }.heightIn(min = 50.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { RadioButton(value == now, null); Text(label, style = MaterialTheme.typography.bodyLarge) }
            }
        }
    },
    confirmButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
)
