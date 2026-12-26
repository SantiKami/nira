package app.nira.browser.ui

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GppBad
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.nira.browser.R
import app.nira.browser.web.PageProblem
import app.nira.browser.web.Tab
import app.nira.browser.web.UrlTools

@Composable
fun Browse(state: AppState) {
    val tab = state.browser.current
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                tab.isHome -> Home(state)
                tab.problem != null -> Problem(tab)
                else -> Page(tab)
            }
            SaveButton(tab, Modifier.align(Alignment.BottomEnd).padding(16.dp)) { state.lookFor(tab.url, tab.media.toList(), tab.title, tab) }
        }
        if (state.finding) FindBar(tab) { state.finding = false; tab.find("") } else BottomBar(state, tab)
    }
}

@Composable
private fun Page(tab: Tab) {
    LaunchedEffect(tab) { tab.wake() }
    AndroidView(
        factory = { FrameLayout(it) },
        modifier = Modifier.fillMaxSize().testTag("page"),
        update = { frame ->
            val web = tab.web
            // This runs once more for the page that has just made room for another tab.
            if (!tab.away && frame.getChildAt(0) !== web) {
                frame.removeAllViews()
                web?.let { (it.parent as? ViewGroup)?.removeView(it); frame.addView(it, FrameLayout.LayoutParams(-1, -1)) }
            }
        },
        onRelease = { it.removeAllViews() },
    )
}

/** Amber and always in the same corner: the one thing people come here for. */
@Composable
private fun SaveButton(tab: Tab, modifier: Modifier, onClick: () -> Unit) {
    AnimatedVisibility(tab.hasVideo, modifier, enter = fadeIn() + slideInVertically { it }, exit = fadeOut() + slideOutVertically { it }) {
        Row(
            Modifier.shadow(6.dp, CircleShape).clip(CircleShape).background(MaterialTheme.colorScheme.tertiaryContainer)
                .clickable(role = Role.Button, onClick = onClick).heightIn(min = 64.dp).padding(start = 20.dp, end = 26.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Download, null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
            Text(stringResource(R.string.save_video), color = MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun BottomBar(state: AppState, tab: Tab) {
    val settings = state.app.settings
    Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        val progress by animateFloatAsState(tab.progress, label = "load")
        Box(Modifier.fillMaxWidth().height(2.dp)) {
            if (tab.progress < 1f) Box(Modifier.fillMaxWidth(progress).height(2.dp).background(MaterialTheme.colorScheme.primary))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (tab.isHome) {
                BarItem(R.string.downloads, { state.go(Place.DOWNLOADS) }) { Icon(Icons.Rounded.Download, null) }
                BarItem(R.string.bookmarks, { state.go(Place.LIBRARY) }) { Icon(Icons.Rounded.CollectionsBookmark, null) }
                BarItem(R.string.tabs, { state.go(Place.TABS) }) { TabCount(state) }
                BarItem(R.string.menu, { state.sheet = Sheet.MENU }) { Icon(Icons.Rounded.MoreVert, null) }
            } else {
                val up = settings.shieldsOn && UrlTools.host(tab.url) !in settings.shieldsOffHosts
                Box {
                    IconAct(if (up) Icons.Rounded.Shield else Icons.Outlined.Shield, R.string.shields,
                        tint = if (up) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline) { state.sheet = Sheet.SHIELDS }
                    if (up && tab.blocked > 0) Text(
                        if (tab.blocked > 99) "99+" else "${tab.blocked}",
                        Modifier.align(Alignment.TopEnd).padding(top = 2.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 5.dp).clearAndSetSemantics {},
                        MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp, lineHeight = 15.sp),
                    )
                }
                Address(tab, Modifier.weight(1f)) { state.go(Place.SEARCH) }
                TabsButton(state)
                IconAct(Icons.Rounded.MoreVert, R.string.menu) { state.sheet = Sheet.MENU }
            }
        }
    }
}

@Composable
private fun Address(tab: Tab, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.padding(horizontal = 2.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick).heightIn(min = 46.dp).padding(start = 14.dp).testTag("address"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val lock = if (tab.secure) Icons.Rounded.Lock else Icons.Rounded.LockOpen
        Icon(lock, stringResource(if (tab.secure) R.string.secure else R.string.insecure), Modifier.size(16.dp),
            if (tab.secure) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
        Text(UrlTools.host(tab.url).ifEmpty { tab.url }, Modifier.weight(1f).padding(horizontal = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
        if (tab.progress < 1f) IconAct(Icons.Rounded.Close, R.string.stop) { tab.stop() } else IconAct(Icons.Rounded.Refresh, R.string.reload) { tab.reload() }
    }
}

@Composable
private fun RowScope.BarItem(label: Int, onClick: () -> Unit, icon: @Composable () -> Unit) = Column(
    Modifier.weight(1f).clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onClick).padding(vertical = 6.dp),
    Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally,
) {
    icon()
    Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
}

@Composable
private fun TabCount(state: AppState) = Box(Modifier.size(24.dp).border(2.dp, LocalContentColor.current, RoundedCornerShape(7.dp)), Alignment.Center) {
    val n = state.browser.tabs.size
    Text(if (n > 99) "∞" else "$n", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelMedium)
}

@Composable
private fun TabsButton(state: AppState) {
    val label = stringResource(R.string.tabs_n, state.browser.tabs.size)
    Box(Modifier.clip(CircleShape).clickable(role = Role.Button) { state.go(Place.TABS) }.size(48.dp).semantics { contentDescription = label }, Alignment.Center) { TabCount(state) }
}

@Composable
private fun FindBar(tab: Tab, onClose: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).padding(start = 8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 16.dp, vertical = 10.dp)) {
            if (text.isEmpty()) Text(stringResource(R.string.find), color = MaterialTheme.colorScheme.onSurfaceVariant)
            BasicTextField(
                text, { text = it; tab.find(it) }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { tab.findNext(true) }),
            )
        }
        IconAct(Icons.Rounded.KeyboardArrowUp, R.string.find_prev) { tab.findNext(false) }
        IconAct(Icons.Rounded.KeyboardArrowDown, R.string.find_next) { tab.findNext(true) }
        IconAct(Icons.Rounded.Close, R.string.close, onClick = onClose)
    }
}

@Composable
private fun Problem(tab: Tab) {
    val (title, body) = when (tab.problem) {
        PageProblem.OFFLINE -> R.string.p_offline to R.string.p_offline_b
        PageProblem.NOT_SECURE -> R.string.p_cert to R.string.p_cert_b
        PageProblem.NO_HTTPS -> R.string.p_http to R.string.p_http_b
        PageProblem.CRASHED -> R.string.p_crash to R.string.p_crash_b
        else -> R.string.p_other to R.string.p_offline_b
    }
    Empty(if (tab.problem == PageProblem.NOT_SECURE) Icons.Rounded.GppBad else Icons.Rounded.CloudOff, stringResource(title), stringResource(body)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Button({ tab.reload() }) { Text(stringResource(R.string.retry)) }
            if (tab.problem == PageProblem.NO_HTTPS) TextButton({ tab.acceptHttp() }) { Text(stringResource(R.string.p_http_go)) }
        }
    }
}
