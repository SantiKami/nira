package app.nira.browser.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.nira.browser.PlayerActivity
import app.nira.browser.R
import app.nira.browser.data.Playlist
import app.nira.browser.data.Repeat
import app.nira.browser.download.Job
import app.nira.browser.download.JobState
import app.nira.browser.download.Kind

/** Every saved song, without anyone having to make a list. */
const val ALL_SONGS = 0L

@Composable
fun PlaylistList(state: AppState, jobs: List<Job>, onOpen: (Long) -> Unit) {
    val lists by state.app.playlists.all.collectAsStateWithLifecycle()
    var naming by remember { mutableStateOf(false) }
    LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)) {
        item { Row1(Icons.Rounded.LibraryMusic, stringResource(R.string.all_songs), Modifier.testTag("allSongs"), note = count(songs(jobs, null).size), onClick = { onOpen(ALL_SONGS) }) }
        items(lists, key = { it.id }) { l -> Row1(Icons.AutoMirrored.Rounded.PlaylistPlay, l.name, Modifier.testTag("playlist"), note = count(songs(jobs, l).size), onClick = { onOpen(l.id) }) }
        item { Row1(Icons.Rounded.Add, stringResource(R.string.new_playlist), Modifier.testTag("newPlaylist"), onClick = { naming = true }) }
    }
    if (naming) NameDialog({ naming = false }) { state.app.playlists.create(it); naming = false }
}

/** One list: play it, mix it, choose what repeats. */
@Composable
fun PlaylistPage(state: AppState, jobs: List<Job>, id: Long, onGone: () -> Unit) {
    val context = LocalContext.current
    val lists by state.app.playlists.all.collectAsStateWithLifecycle()
    val settings = state.app.settings
    val list = lists.firstOrNull { it.id == id }
    val songs = songs(jobs, list)
    var doomed by remember { mutableStateOf(false) }
    fun play(at: Int, mix: Boolean = false) { state.browser.current.pauseMedia(); PlayerActivity.playAll(context, songs, at, mix) }

    Row(Modifier.padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(list?.name ?: stringResource(R.string.all_songs), style = MaterialTheme.typography.titleLarge)
            Text(count(songs.size), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (list != null) IconAct(Icons.Rounded.Delete, R.string.delete_playlist) { doomed = true }
    }
    if (songs.isEmpty()) Empty(Icons.Rounded.LibraryMusic, stringResource(R.string.empty_playlist), stringResource(if (list == null) R.string.no_downloads_hint else R.string.empty_playlist_hint))
    else {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp)) {
            Button({ play(0) }, Modifier.weight(1f).heightIn(min = 54.dp).testTag("playAll")) { Icon(Icons.Rounded.PlayArrow, null); Text(stringResource(R.string.play_all), Modifier.padding(start = 8.dp)) }
            OutlinedButton({ play(songs.indices.random(), true) }, Modifier.weight(1f).heightIn(min = 54.dp).testTag("mix")) { Icon(Icons.Rounded.Shuffle, null); Text(stringResource(R.string.shuffle), Modifier.padding(start = 8.dp)) }
        }
        val repeat = settings.repeat
        Row1(if (repeat == Repeat.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, stringResource(R.string.repeat), Modifier.testTag("repeat"),
            note = stringResource(when (repeat) { Repeat.ALL -> R.string.repeat_all; Repeat.ONE -> R.string.repeat_one; Repeat.OFF -> R.string.repeat_off }),
            onClick = { settings.repeat = Repeat.entries[(repeat.ordinal + 1) % Repeat.entries.size] })
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(songs, key = { it.id }) { job ->
                JobRow(state, job, Modifier.animateItem(), onOpen = { play(songs.indexOf(job)) }, onRemove = null) { close ->
                    if (list != null) {
                        if (job != songs.first()) DropdownMenuItem({ Text(stringResource(R.string.move_up)) }, { close(); state.app.playlists.move(id, job.id, -1) })
                        if (job != songs.last()) DropdownMenuItem({ Text(stringResource(R.string.move_down)) }, { close(); state.app.playlists.move(id, job.id, 1) })
                        DropdownMenuItem({ Text(stringResource(R.string.leave_playlist)) }, { close(); state.app.playlists.remove(id, job.id) })
                    }
                }
            }
        }
    }
    if (doomed) Ask(stringResource(R.string.delete_playlist) + "?", stringResource(R.string.delete_playlist_body), stringResource(R.string.delete), stringResource(R.string.cancel), { onGone(); state.app.playlists.delete(id) }, { doomed = false }, danger = true)
}

/** Which list should this one go into? */
@Composable
fun AddToPlaylist(state: AppState, job: Job, onClose: () -> Unit) {
    val lists by state.app.playlists.all.collectAsStateWithLifecycle()
    var naming by remember { mutableStateOf(false) }
    fun put(id: Long) { state.app.playlists.add(id, job.id); state.say(R.string.added_playlist); onClose() }
    if (naming || lists.isEmpty()) return NameDialog(onClose) { put(state.app.playlists.create(it)) }
    AlertDialog(onClose, title = { Text(stringResource(R.string.add_playlist), style = MaterialTheme.typography.titleLarge) },
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
        text = {
            LazyColumn {
                items(lists, key = { it.id }) { l -> Row1(Icons.AutoMirrored.Rounded.PlaylistPlay, l.name, onClick = { put(l.id) }) }
                item { Row1(Icons.Rounded.Add, stringResource(R.string.new_playlist), onClick = { naming = true }) }
            }
        })
}

@Composable
private fun NameDialog(onClose: () -> Unit, onName: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(onClose, title = { Text(stringResource(R.string.new_playlist), style = MaterialTheme.typography.titleLarge) },
        text = { OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth().testTag("playlistName"), label = { Text(stringResource(R.string.playlist_name)) }, singleLine = true) },
        confirmButton = { TextButton({ onName(name) }, Modifier.testTag("playlistCreate"), enabled = name.isNotBlank()) { Text(stringResource(R.string.create)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun count(n: Int) = stringResource(R.string.n_songs, n)

/** @param list null = every saved song. */
private fun songs(jobs: List<Job>, list: Playlist?): List<Job> {
    val done = jobs.filter { it.state == JobState.DONE && it.uri != null }
    if (list == null) return done.filter { it.kind == Kind.AUDIO }
    val byId = done.associateBy { it.id }
    return list.jobs.mapNotNull(byId::get)
}
