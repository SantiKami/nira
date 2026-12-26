package app.nira.browser.play

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import app.nira.browser.download.Sound
import app.nira.browser.nira
import app.nira.browser.web.Tab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import java.net.HttpURLConnection
import java.net.URL

/** A YouTube video, and the list it is played from. */
data class Song(val id: String, val list: String?) {
    fun address(origin: String, ms: Long) = "$origin/watch?v=$id" + (list?.let { "&list=$it" } ?: "") + "&t=${ms / 1000}s"
}

/**
 * YouTube lets a page without ads wait before every song. With the screen off nobody needs the page, only the sound:
 * so the next song is fetched while the present one still plays, and follows it at once.
 * The page follows silently from song to song, so that it knows the way back and is where the sound is when someone looks at it.
 * Whenever something here fails, the page plays on by itself as it always did.
 */
@OptIn(UnstableApi::class)
class Ahead(private val context: Context, private val scope: CoroutineScope, private val page: Tab, private val changed: () -> Unit) {
    private val sounds = HashMap<String, Sound>()
    private var after: Song? = null
    private var work: Job? = null
    private var next: Song? = null
    /** When the player was last told to play. */
    private var asked = 0L

    /** The song that sounds from here instead of from the page. */
    var now: Song? = null; private set
    val title get() = now?.let { synchronized(sounds) { sounds[it.id] }?.title }
    val wantsToPlay: Boolean get() = player.playWhenReady
    val at: Long get() = player.currentPosition
    /** The page is being given its song back. */
    private var returning = false

    private val player: ExoPlayer by lazy {
        // The player's own threads ask for the addresses.
        val source = ResolvingDataSource.Factory(DefaultHttpDataSource.Factory()) { spec -> synchronized(sounds) { sounds[spec.uri.host] }?.let { spec.withUri(Uri.parse(it.url)).withRequestHeaders(it.headers) } ?: spec }
        ExoPlayer.Builder(context, ProgressiveMediaSource.Factory(source))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_NETWORK).build().apply { addListener(watcher) }
    }
    private var made = false

    private val watcher = object : Player.Listener {
        override fun onMediaItemTransition(item: MediaItem?, reason: Int) { if (now != null && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) begin() }
        override fun onPlayWhenReadyChanged(on: Boolean, reason: Int) {
            if (now == null) return
            // Android may refuse the loudspeaker to an app out of sight. The page had it, so go on without asking; calls silence it all the same.
            if (!on && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS && SystemClock.elapsedRealtime() - asked < 1500) {
                android.util.Log.i("Nira", "no audio focus")
                player.setAudioAttributes(player.audioAttributes, false)
                player.play()
            }
            changed()
        }
        override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED && now != null && work?.isActive != true) back(next, 0) }
        override fun onPlayerError(error: PlaybackException) {
            android.util.Log.w("Nira", "next song", error)
            // Its address may have gone bad. The page can still play it.
            (now ?: next)?.let { context.nira.media.forget(address(it)) }
            val song = now ?: return drop()
            back(song, at)
        }
    }

    /**
     * Looks at the song that plays, wherever that is, and gets ready for the one after it.
     * @return milliseconds until the page's song should be followed by ours; null when there is nothing to do yet
     */
    suspend fun look(): Long? {
        now?.let { song ->
            if (player.duration > 0 && player.duration - player.currentPosition < EARLY) prepare(song)
            return null
        }
        val (song, left) = page.song() ?: return null
        if (left < EARLY) prepare(song)
        return (left - CUT).takeIf { after == song && next != null && work?.isActive != true }
    }

    private fun prepare(song: Song) {
        if (after == song) return
        after = song
        next = null
        work?.cancel()
        if (now == null && made) drop()
        work = scope.launch {
            val start = System.currentTimeMillis()
            try {
                val coming = page.songAfter(song) ?: error("nothing follows")
                next = coming
                val sound = sound(address(coming), false) ?: sound(address(coming), true) ?: error("refused")
                synchronized(sounds) { sounds[coming.id] = sound }
                made = true
                player.addMediaItem(MediaItem.fromUri("nira://${coming.id}"))
                player.prepare()
                android.util.Log.i("Nira", "next song ready after ${System.currentTimeMillis() - start} ms")
                // It came late: the song before is over already.
                if (now != null && player.playbackState == Player.STATE_ENDED) { player.seekToNextMediaItem(); begin() }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                android.util.Log.w("Nira", "next song stays with the page", e)
                val missed = next
                if (now == null) next = null else if (player.playbackState == Player.STATE_ENDED) back(missed, 0)
            }
        }
    }

    /** Now and then YouTube gives an address that stops working after the first minute, so look whether the end can be had too. */
    private suspend fun sound(address: String, again: Boolean): Sound? {
        val s = runInterruptible(Dispatchers.IO) { context.nira.media.sound(address, again) }
        delay(s.readyAt - System.currentTimeMillis())
        return s.takeIf {
            runInterruptible(Dispatchers.IO) {
                runCatching {
                    val c = URL(s.url).openConnection() as HttpURLConnection
                    try {
                        c.connectTimeout = 8000; c.readTimeout = 8000
                        s.headers.forEach(c::setRequestProperty)
                        c.setRequestProperty("Range", "bytes=${(s.bytes - 1).coerceAtLeast(0)}-")
                        c.responseCode in 200..299
                    } finally { c.disconnect() }
                }.getOrDefault(false)
            }
        }
    }

    /** The page's song is over. */
    fun takeOver() {
        page.pauseMedia()
        begin()
        play(true)
    }

    private fun begin() {
        now = next ?: return
        // What has been played isn't needed any more.
        if (player.currentMediaItemIndex > 0) player.removeMediaItems(0, player.currentMediaItemIndex)
        synchronized(sounds) { sounds.keys.retainAll(setOf(now!!.id)) }
        if (!returning) { page.hush(true, still = true); page.go(now!!) }
        changed()
    }

    /** Out of sight again before the page had its song back. Quiet for calls and other apps, as usual. */
    fun leave() {
        val song = now ?: return
        returning = false
        page.hush(true, still = true); page.go(song)
        asked = SystemClock.elapsedRealtime()
        player.setAudioAttributes(player.audioAttributes, true)
    }

    fun play(on: Boolean) { asked = SystemClock.elapsedRealtime(); player.playWhenReady = on }

    /** The page has to go on without this player. */
    private fun back(song: Song?, ms: Long) {
        val on = wantsToPlay
        drop()
        after = null
        if (song != null) scope.launch {
            if (!on) page.hush(true)
            open(song, ms)
            for (i in 1..100) { if (page.place()?.flows == true) break; delay(300) }
            if (!on) page.pauseMedia()
            page.hush(false); page.unmute()
            page.playsAlone(false)
        }
        changed()
    }

    /** Has the page play this, preferably without loading everything anew: then it would forget what came before. */
    private suspend fun open(song: Song, ms: Long) {
        page.playsAlone(true)
        page.go(song)
        repeat(15) { if (page.shows(song)) return page.playFrom(ms); delay(200) }
        page.open(song.address(origin(), ms))
    }

    /** The app is in front again: the page takes over, at the very same place in the song, once it really plays. */
    suspend fun giveBack() {
        var song = now ?: return
        val paused = !wantsToPlay
        returning = true
        // The page starting to play would otherwise silence this player before anything is heard from the page.
        player.setAudioAttributes(player.audioAttributes, false)
        page.hush(true)
        open(song, at)
        var lead = 0L; var tries = 0; var ran = false; var idle = 0
        while (true) {
            delay(200)
            // Paused, and the page doesn't play either: a minute is enough.
            idle = if (wantsToPlay) 0 else idle + 1
            // Opened something else, or the page got the song back already: whatever it does now is right.
            if (idle > 300 || now == null) break
            if (now == song && !page.shows(song)) {
                // Near the end of a song the page may just be the first to go on to the next.
                val follows = next?.let { page.shows(it) } == true
                // Ours may have gone on while the page was asked.
                if (now != song || follows && player.duration - at < 6000) continue
                break
            }
            if (now != song) { song = now!!; ran = false; open(song, at); continue }
            // Also after a page has been loaded anew.
            page.hush(true)
            val there = page.place() ?: continue
            if (!there.flows) {
                // It ran and was paused by hand.
                if (ran && there.paused) break
                continue
            }
            ran = true
            if (paused) { page.playFrom(at); page.pauseMedia(); break }
            val late = at - there.at
            if (late in -NEAR..NEAR || tries >= 6) {
                android.util.Log.i("Nira", "page has the song back, $late ms apart after $tries tries")
                page.hush(false); page.unmute(); delay(150)
                break
            }
            // Finding a place takes the page a moment, in which the song goes on.
            tries++; lead = (lead + late).coerceIn(0, 4000)
            page.playFrom(at + lead)
            delay(400)
        }
        page.playsAlone(false)
    }

    private fun origin() = "https://" + page.url.substringAfter("://").substringBefore('/')
    private fun address(song: Song) = "https://www.youtube.com/watch?v=${song.id}"

    private fun drop() {
        letGo(); next = null; returning = false
        // Otherwise the next one that is made ready would start at once.
        if (made) { player.pause(); player.stop(); player.clearMediaItems() }
    }

    /** The page may be heard again. */
    private fun letGo() { if (now != null) { page.hush(false); page.unmute() }; now = null }

    fun release() { work?.cancel(); letGo(); if (made) player.release(); made = false }

    private companion object {
        /** Asking takes seconds, on a slow phone maybe half a minute. Earlier than this it would often be for nothing. */
        const val EARLY = 180_000L
        /** Stops the page just before it would go on by itself. */
        const val CUT = 400L
        /** Nobody notices this much, in milliseconds. */
        const val NEAR = 250L
    }
}
