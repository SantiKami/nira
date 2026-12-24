package app.nira.browser.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPasteGo
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.nira.browser.PlayerActivity
import app.nira.browser.R
import app.nira.browser.download.JobState
import app.nira.browser.download.Kind
import app.nira.browser.web.UrlTools
import java.text.NumberFormat

private class Site(val name: String, val url: String, val color: Color)

private val STARTERS = listOf(
    Site("YouTube", "https://m.youtube.com/", Color(0xFFC4302B)), Site("TikTok", "https://www.tiktok.com/", Color(0xFF3D5159)),
    Site("Facebook", "https://m.facebook.com/", Color(0xFF2C5FB3)), Site("Instagram", "https://www.instagram.com/", Color(0xFFA5387A)),
)

@Composable
fun Home(state: AppState) {
    val context = LocalContext.current
    val settings = state.app.settings
    val jobs by state.app.downloads.jobs.collectAsStateWithLifecycle()
    val saved = remember(jobs) { jobs.filter { it.state == JobState.DONE && it.kind != Kind.FILE }.take(6) }
    val pinned = remember { state.app.db.bookmarks().take(8) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 560.dp).padding(horizontal = 20.dp), Arrangement.spacedBy(24.dp)) {
            Text("Nira", Modifier.padding(top = 36.dp), MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.headlineMedium)

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth().clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(role = Role.Button) { state.go(Place.SEARCH) }.heightIn(min = 58.dp).padding(horizontal = 20.dp).testTag("search"),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.search_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                }
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.tertiaryContainer)
                        .clickable(role = Role.Button) { clipLink(context)?.let { state.lookFor(it) } ?: state.say(R.string.paste_none) }
                        .heightIn(min = 72.dp).padding(horizontal = 20.dp, vertical = 12.dp).testTag("paste"),
                    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
                ) {
                    val on = MaterialTheme.colorScheme.onTertiaryContainer
                    Icon(Icons.Rounded.ContentPasteGo, null, tint = on)
                    Column {
                        Text(stringResource(R.string.paste_link), color = on, style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.paste_link_hint), color = on, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            // Android wants one yes before Nira may replace itself. Asked by whoever sets up the phone, not on some later day.
            var allowed by remember { mutableStateOf(state.app.appUpdate.allowed) }
            LifecycleResumeEffect(Unit) { allowed = state.app.appUpdate.allowed; onPauseOrDispose {} }
            val ask = state.app.appUpdate.possible && !allowed && !settings.installAsked
            if (ask) Column(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.primaryContainer).padding(start = 20.dp, top = 18.dp, end = 12.dp, bottom = 6.dp).testTag("allowUpdates"),
            ) {
                val on = MaterialTheme.colorScheme.onPrimaryContainer
                Text(stringResource(R.string.allow_title), Modifier.padding(end = 8.dp), on, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.allow_body), Modifier.padding(top = 4.dp, end = 8.dp), on, style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.align(Alignment.End)) {
                    TextButton({ settings.installAsked = true }) { Text(stringResource(R.string.later)) }
                    TextButton({ context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))) }) { Text(stringResource(R.string.allow)) }
                }
            }

            if (!ask && !settings.welcomed) Column(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer).padding(start = 20.dp, top = 18.dp, end = 12.dp, bottom = 6.dp),
            ) {
                Text(stringResource(R.string.welcome_title), Modifier.padding(end = 8.dp), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.welcome_body), Modifier.padding(top = 4.dp, end = 8.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                TextButton({ settings.welcomed = true }, Modifier.align(Alignment.End)) { Text(stringResource(R.string.got_it)) }
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Head(R.string.shortcuts)
                val sites = pinned.map { Site(it.title, it.url, tint(it.url)) } + STARTERS
                sites.distinctBy { UrlTools.host(it.url) + it.url.takeIf { u -> pinned.any { p -> p.url == u } }.orEmpty() }.take(6).chunked(3).forEach { line ->
                    Row(Modifier.fillMaxWidth()) {
                        line.forEach { SiteTile(it, Modifier.weight(1f)) { state.open(it.url) } }
                        repeat(3 - line.size) { Box(Modifier.weight(1f)) }
                    }
                }
            }

            if (saved.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Head(R.string.recent, Modifier.weight(1f))
                    TextButton({ state.go(Place.DOWNLOADS) }) { Text(stringResource(R.string.see_all)) }
                }
                saved.take(3).forEach { job ->
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { PlayerActivity.play(context, job) }.padding(vertical = 6.dp),
                        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
                    ) {
                        Picture(job.uri.takeIf { job.kind == Kind.VIDEO } ?: job.thumb, Modifier.width(96.dp).height(54.dp).clip(MaterialTheme.shapes.small), if (job.kind == Kind.AUDIO) Icons.Rounded.MusicNote else Icons.Rounded.Movie)
                        Text(job.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }

            if (settings.blockedTotal > 0) Row(Modifier.padding(bottom = 24.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Icon(Icons.Rounded.Shield, null, Modifier.size(18.dp), MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.blocked_total, NumberFormat.getInstance().format(settings.blockedTotal)), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Head(text: Int, modifier: Modifier = Modifier) =
    Text(stringResource(text), modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

@Composable
private fun SiteTile(site: Site, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp, horizontal = 2.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(68.dp).clip(MaterialTheme.shapes.medium).background(site.color), Alignment.Center) {
            Text(site.name.trim().take(1).uppercase(), color = Color.White, style = MaterialTheme.typography.titleLarge)
        }
        Text(site.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
    }
}

private val TINTS = listOf(0xFF37695A, 0xFF5A5F8C, 0xFF8A5140, 0xFF3F6B86, 0xFF7A5C2E, 0xFF75506E).map { Color(it) }
private fun tint(url: String) = TINTS[Math.floorMod(UrlTools.host(url).hashCode(), TINTS.size)]

/** Only ever called from a tap; the app never watches the clipboard. */
fun clipLink(context: Context): String? {
    val clip = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip ?: return null
    return if (clip.itemCount == 0) null else UrlTools.firstLink(clip.getItemAt(0).coerceToText(context).toString())
}
