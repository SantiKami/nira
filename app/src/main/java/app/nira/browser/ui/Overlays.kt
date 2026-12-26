package app.nira.browser.ui

import kotlinx.coroutines.delay
import app.nira.browser.download.Part
import app.nira.browser.download.PageInfo
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.nira.browser.R
import app.nira.browser.data.Page
import app.nira.browser.download.Kind
import app.nira.browser.download.MediaInfo
import app.nira.browser.download.Subtitle
import app.nira.browser.download.SubtitlePicker
import app.nira.browser.web.UrlTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ---------- Address and search ----------

@Composable
fun SearchScreen(state: AppState) = Screen {
    val tab = state.browser.current
    var field by remember { mutableStateOf(TextFieldValue(tab.url, TextRange(0, tab.url.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val hits by produceState(emptyList<Page>(), field.text) {
        val typed = field.text.trim()
        value = withContext(Dispatchers.IO) { if (typed.isEmpty() || typed == tab.url) state.app.db.history(8) else state.app.db.suggest(typed) }
    }
    val go = { if (field.text.isNotBlank()) state.open(field.text) }

    Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAct(Icons.AutoMirrored.Rounded.ArrowBack, R.string.back) { state.back() }
        Box(Modifier.weight(1f).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 18.dp, end = 2.dp).heightIn(min = 50.dp), Alignment.CenterStart) {
            if (field.text.isEmpty()) Text(stringResource(R.string.search_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(
                    field, { field = it }, Modifier.weight(1f).focusRequester(focus).testTag("addressField"), singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false), keyboardActions = KeyboardActions(onGo = { go() }),
                )
                if (field.text.isNotEmpty()) IconAct(Icons.Rounded.Close, R.string.clear) { field = TextFieldValue("") }
            }
        }
    }
    LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
        val typed = field.text.trim()
        if (typed.isNotEmpty() && typed != tab.url) item {
            Row1(Icons.Rounded.Search, typed, note = state.app.settings.search.label, onClick = { go() })
        }
        items(hits, key = { it.url }) { PageRow(it, Icons.Rounded.History) { state.open(it.url) } }
    }
}

@Composable
fun PageRow(page: Page, icon: androidx.compose.ui.graphics.vector.ImageVector, end: @Composable () -> Unit = {}, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 60.dp).padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(page.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text(UrlTools.host(page.url) + UrlTools.path(page.url).takeIf { it != "/" }.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        end()
    }
}

// ---------- Tabs ----------

@Composable
fun TabsScreen(state: AppState) = Screen {
    val browser = state.browser
    Bar(stringResource(R.string.tabs), { state.back() }) { TextButton({ browser.closeAll(); state.browse() }) { Text(stringResource(R.string.close_all)) } }
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(browser.tabs, key = { it.id }) { tab ->
            val on = tab === browser.current
            val name = if (tab.isHome) stringResource(R.string.home) else tab.title.ifBlank { UrlTools.host(tab.url) }
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainer)
                    .then(if (on) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.medium) else Modifier)
                    .clickable { browser.select(tab); state.browse() }.heightIn(min = 68.dp).padding(start = 16.dp, end = 4.dp),
                Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
            ) {
                val icon = tab.icon
                if (icon != null) androidx.compose.foundation.Image(androidx.compose.ui.graphics.painter.BitmapPainter(icon.asImage()), null, Modifier.size(24.dp).clip(MaterialTheme.shapes.small))
                else Icon(if (tab.isHome) Icons.Rounded.Home else Icons.Rounded.Search, null, Modifier.size(24.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f)) {
                    Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    if (!tab.isHome) Text(UrlTools.host(tab.url), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                androidx.compose.material3.IconButton({ browser.close(tab) }) { Icon(Icons.Rounded.Close, stringResource(R.string.close_tab, name)) }
            }
        }
    }
    Button({ browser.add(); state.browse() }, Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 52.dp)) {
        Icon(Icons.Rounded.Add, null); Text(stringResource(R.string.new_tab), Modifier.padding(start = 8.dp))
    }
}

private fun android.graphics.Bitmap.asImage() = run { asImageBitmap() }

// ---------- Sheets ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheets(state: AppState, onSave: (MediaInfo, Kind, Int, String, Long, String?) -> Unit, onShare: (String) -> Unit) {
    val sheet = state.sheet ?: return
    ModalBottomSheet({ state.closeSheet() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.background) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            when (sheet) {
                Sheet.SHIELDS -> ShieldsSheet(state)
                Sheet.MENU -> MenuSheet(state, onShare)
                Sheet.MEDIA -> MediaSheet(state, onSave)
                Sheet.PARTS -> PartsSheet(state)
            }
        }
    }
}

@Composable
private fun ShieldsSheet(state: AppState) {
    val settings = state.app.settings
    val tab = state.browser.current
    val host = UrlTools.host(tab.url)
    val up = settings.shieldsOn && host !in settings.shieldsOffHosts
    Column(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(host, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(if (!settings.shieldsOn) R.string.shields_all_off else if (up) R.string.shields_on else R.string.shields_off), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(up, { on ->
                if (on) { settings.shieldsOn = true; settings.shieldsOffHosts -= host } else settings.shieldsOffHosts += host
                tab.reload()
            }, Modifier.testTag("shieldSwitch"))
        }
        if (up) Text(stringResource(R.string.shields_count, tab.blocked), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.shields_help), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(if (tab.secure) R.string.secure else R.string.insecure), style = MaterialTheme.typography.bodyMedium, color = if (tab.secure) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
        if (up && tab.blockedHosts.isNotEmpty()) {
            HorizontalDivider()
            tab.blockedHosts.take(12).forEach { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun MenuSheet(state: AppState, onShare: (String) -> Unit) {
    val tab = state.browser.current
    val close = { state.sheet = null }
    if (!tab.isHome) {
        val db = state.app.db
        var marked by remember { mutableStateOf(db.isBookmarked(tab.url)) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.SpaceEvenly) {
            IconAct(Icons.AutoMirrored.Rounded.ArrowBack, R.string.back, enabled = tab.canBack) { tab.back(); close() }
            IconAct(Icons.AutoMirrored.Rounded.ArrowForward, R.string.forward, enabled = tab.canForward) { tab.forward(); close() }
            IconAct(Icons.Rounded.Refresh, R.string.reload) { tab.reload(); close() }
            IconAct(if (marked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, if (marked) R.string.bookmark_remove else R.string.bookmark_add, tint = if (marked) MaterialTheme.colorScheme.primary else Color.Unspecified) {
                if (marked) db.unbookmark(tab.url) else { db.bookmark(tab.url, tab.title); state.say(R.string.bookmark_added) }
                marked = !marked
            }
            IconAct(Icons.Rounded.Share, R.string.share) { close(); onShare(tab.url) }
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Row1(Icons.Rounded.Home, stringResource(R.string.home), onClick = { tab.home(); close() })
    }
    if (PageInfo.videoId(tab.url) != null && "/watch" in tab.url) Row1(Icons.AutoMirrored.Rounded.QueueMusic, stringResource(R.string.parts), Modifier.testTag("parts"), note = stringResource(R.string.parts_b), onClick = { state.sheet = Sheet.PARTS })
    Row1(Icons.Rounded.Add, stringResource(R.string.new_tab), onClick = { state.browser.add(); close() })
    Row1(Icons.Rounded.Download, stringResource(R.string.downloads), onClick = { state.go(Place.DOWNLOADS) })
    Row1(Icons.Rounded.CollectionsBookmark, stringResource(R.string.library), onClick = { state.go(Place.LIBRARY) })
    if (!tab.isHome) {
        Row1(Icons.Rounded.FindInPage, stringResource(R.string.find), onClick = { close(); state.finding = true })
        Row1(Icons.Rounded.Computer, stringResource(R.string.desktop_site), onClick = { tab.showDesktop(!tab.desktop); close() }) { Switch(tab.desktop, null) }
    }
    Row1(Icons.Rounded.Settings, stringResource(R.string.settings), onClick = { state.go(Place.SETTINGS) })
    Row1(Icons.Rounded.Info, stringResource(R.string.s_about), Modifier.testTag("about"), note = updateStatus(state), onClick = { state.go(Place.ABOUT) })
}

/** The songs of a long video: tap one to hear it, over and over if wanted. */
@Composable
private fun PartsSheet(state: AppState) {
    val tab = state.browser.current
    val settings = state.app.settings
    var parts by remember { mutableStateOf<List<Part>?>(null) }
    var at by remember { mutableStateOf(-1.0) }
    LaunchedEffect(tab) { parts = tab.parts() }
    LaunchedEffect(tab) { while (true) { tab.part()?.let { at = it.first }; delay(1000) } }
    Text(stringResource(R.string.parts), Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleLarge)
    val list = parts
    if (list.isNullOrEmpty()) return Text(stringResource(if (list == null) R.string.working else R.string.parts_none), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    val now = list.lastOrNull { it.from <= at }
    val loop = { on: Boolean -> settings.loopPart = on; now?.let { tab.playPart(it, on, move = false) }; Unit }
    Row1(Icons.Rounded.RepeatOne, stringResource(R.string.parts_loop), Modifier.testTag("loopPart"), note = stringResource(R.string.parts_loop_b), onClick = { loop(!settings.loopPart) }) { Switch(settings.loopPart, loop) }
    HorizontalDivider()
    list.forEachIndexed { i, p ->
        Row(Modifier.fillMaxWidth().clickable { tab.playPart(p, settings.loopPart); state.sheet = null }.heightIn(min = 56.dp).padding(horizontal = 24.dp, vertical = 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            val color = if (p == now) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            Text(android.text.format.DateUtils.formatElapsedTime(p.from.toLong()), color = color, style = MaterialTheme.typography.bodyMedium)
            Text(p.title.ifEmpty { stringResource(R.string.part_n, i + 1) }, Modifier.weight(1f), color, style = MaterialTheme.typography.bodyLarge)
            if (p == now) Icon(Icons.Rounded.GraphicEq, stringResource(R.string.part_now), tint = color)
        }
    }
}

@Composable
private fun MediaSheet(state: AppState, onSave: (MediaInfo, Kind, Int, String, Long, String?) -> Unit) {
    when (val l = state.lookup) {
        Lookup.Working -> Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp), Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.looking), style = MaterialTheme.typography.titleLarge)
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.tertiary)
            Text(stringResource(R.string.looking_first), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        is Lookup.Failed -> Column(Modifier.fillMaxWidth().padding(24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.SearchOff, null, Modifier.size(40.dp), MaterialTheme.colorScheme.outline)
            Text(stringResource(l.why.text()), style = MaterialTheme.typography.bodyLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Button({ state.lookAgain() }) { Text(stringResource(R.string.retry)) }
        }
        is Lookup.Ready -> {
            var picked by remember(l) { mutableStateOf(l.items.singleOrNull()) }
            val item = picked
            if (item != null) Choose(item, state.app.settings, onSave)
            else {
                Text(stringResource(R.string.several_found, l.items.size), Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
                l.items.forEach { m ->
                    Row(Modifier.fillMaxWidth().clickable { picked = m }.padding(horizontal = 24.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        Picture(m.thumb, Modifier.width(112.dp).aspectRatio(16 / 9f).clip(MaterialTheme.shapes.small), Icons.Rounded.Movie)
                        Text(m.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Choose(m: MediaInfo, settings: app.nira.browser.data.Settings, onSave: (MediaInfo, Kind, Int, String, Long, String?) -> Unit) {
    val context = LocalContext.current
    var kind by remember(m) { mutableStateOf(if (m.videos.isEmpty()) Kind.AUDIO else Kind.VIDEO) }
    // 1080p is plenty on a phone and far smaller than 4K, so start there.
    var video by remember(m) { mutableStateOf(m.videos.firstOrNull { it.label in 1..1080 } ?: m.videos.firstOrNull()) }
    var audio by remember(m) { mutableStateOf("m4a") }
    // One tap is enough for nearly everyone; the rest stays out of the way until asked for.
    var more by remember(m) { mutableStateOf(false) }
    var subs by remember(m) { mutableStateOf(m.subs) }
    var choosing by remember(m) { mutableStateOf(false) }
    val auto = stringResource(R.string.subs_auto)
    fun name(s: Subtitle) = language(s.lang) + if (s.auto) " ($auto)" else ""
    val save = { what: Kind ->
        if (what == Kind.VIDEO) onSave(m, what, video?.height ?: 0, audio, video?.bytes ?: 0, SubtitlePicker.pack(subs).takeIf { settings.saveSubs }) else onSave(m, what, 0, audio, m.audioBytes, null)
    }

    Column(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                Picture(m.thumb, Modifier.width(136.dp).aspectRatio(16 / 9f).clip(MaterialTheme.shapes.small), Icons.Rounded.Movie)
                if (m.seconds > 0) Text(clock(m.seconds), Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(MaterialTheme.shapes.small).background(Color(0xCC000000)).padding(horizontal = 6.dp), Color.White, style = MaterialTheme.typography.labelMedium)
            }
            Column {
                Text(m.title, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                m.by?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        if (m.live) { Text(stringResource(R.string.live_now), style = MaterialTheme.typography.bodyLarge); return@Column }
        if (!more) {
            if (m.videos.isNotEmpty()) BigButton(Icons.Rounded.Download, R.string.save_video, listOfNotNull(video?.label?.takeIf { it > 0 }?.let { "${it}p" }, sizeText(video?.bytes ?: 0), subs.firstOrNull()?.takeIf { settings.saveSubs }?.let { s ->
                // YouTube often refuses its own translations; then the next one is what you get.
                val other = subs.getOrNull(1)?.takeIf { s.auto && !s.here }
                if (other == null) stringResource(R.string.subs_in, language(s.lang)) else stringResource(R.string.subs_or, language(s.lang), language(other.lang))
            }).joinToString(" · "), true, "download") { save(Kind.VIDEO) }
            if (m.hasAudio) BigButton(Icons.Rounded.MusicNote, R.string.save_audio, sizeText(m.audioBytes), m.videos.isEmpty(), "downloadAudio") { save(Kind.AUDIO) }
            TextButton({ more = true }, Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp).testTag("more")) { Text(stringResource(R.string.more_choices)) }
            Text(stringResource(R.string.rights_note), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        if (m.videos.isNotEmpty() && m.hasAudio) SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(kind == Kind.VIDEO, { kind = Kind.VIDEO }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.video)) }
            SegmentedButton(kind == Kind.AUDIO, { kind = Kind.AUDIO }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.audio)) }
        }
        Column {
            if (kind == Kind.VIDEO) m.videos.forEach { v ->
                val name = if (v.label <= 0) stringResource(R.string.best_quality) else "${v.label}p" + (if (v.fps > 30) " · ${v.fps} fps" else "")
                Option(name, sizeText(v.bytes), v == video) { video = v }
            } else {
                Option(stringResource(R.string.audio_original), sizeText(m.audioBytes), audio == "m4a") { audio = "m4a" }
                Option(stringResource(R.string.audio_mp3), null, audio == "mp3") { audio = "mp3" }
            }
        }
        if (kind == Kind.VIDEO && m.subs.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).toggleable(settings.saveSubs, role = Role.Switch) { settings.saveSubs = it }.heightIn(min = 56.dp).testTag("subs"),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Subtitles, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.subs), style = MaterialTheme.typography.bodyLarge)
                    Text(subs.joinToString(", ") { name(it) }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(settings.saveSubs, null)
            }
            if (settings.saveSubs && m.allSubs.size > 1) TextButton({ choosing = true }, Modifier.heightIn(min = 48.dp).testTag("subLanguage")) { Text(stringResource(R.string.subs_other)) }
            if (choosing) {
                // By name, as one language can come in several spellings; the likely ones on top.
                val all = remember(m) { m.allSubs.distinctBy { language(it.lang) }.sortedWith(compareBy({ s -> listOf(settings.subLang, "en", m.spoken).indexOf(s.lang.substringBefore('-')).let { if (it < 0) 9 else it } }, { it.auto }, { language(it.lang) })) }
                AlertDialog({ choosing = false }, title = { Text(stringResource(R.string.subs_other), style = MaterialTheme.typography.titleLarge) },
                    confirmButton = { TextButton({ choosing = false }) { Text(stringResource(R.string.cancel)) } },
                    text = {
                        LazyColumn(Modifier.testTag("languages")) {
                            items(all) { s -> Option(name(s), null, language(s.lang) == subs.firstOrNull()?.let { language(it.lang) }) { subs = SubtitlePicker.pick(m.allSubs, m.spoken, s.lang); choosing = false } }
                        }
                    })
            }
        }
        val label = if (kind == Kind.VIDEO) video?.label?.takeIf { it > 0 }?.let { "${it}p" } else audio.uppercase()
        Button(
            { save(kind) },
            Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("download"),
            colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer),
        ) {
            Icon(Icons.Rounded.Download, null)
            Text(if (label == null) stringResource(R.string.download) else stringResource(R.string.download_n, label), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge)
        }
        Text(stringResource(R.string.rights_note), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A language's name in the language of the phone. */
fun language(tag: String): String = java.util.Locale.forLanguageTag(tag.removeSuffix("-orig")).let { l -> l.getDisplayName().takeIf { l.language.isNotEmpty() && l.variant.isEmpty() } ?: java.util.Locale(tag.substringBefore('-')).displayName }

@Composable
private fun BigButton(icon: androidx.compose.ui.graphics.vector.ImageVector, text: Int, note: String, main: Boolean, tag: String, onClick: () -> Unit) = Button(
    onClick, Modifier.fillMaxWidth().heightIn(min = 72.dp).testTag(tag), shape = MaterialTheme.shapes.large,
    colors = if (main) ButtonDefaults.buttonColors(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
    else ButtonDefaults.buttonColors(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurface),
) {
    Icon(icon, null, Modifier.size(30.dp))
    Column(Modifier.weight(1f).padding(start = 16.dp)) {
        Text(stringResource(text), style = MaterialTheme.typography.titleLarge)
        Text(note, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun sizeText(bytes: Long) = if (bytes > 0) stringResource(R.string.about_size, LocalContext.current.size(bytes)) else stringResource(R.string.size_unknown)

@Composable
private fun Option(name: String, size: String?, on: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).selectable(on, role = Role.RadioButton, onClick = onClick).heightIn(min = 50.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        RadioButton(on, null, Modifier.padding(start = 2.dp))
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        if (size != null) Text(size, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
