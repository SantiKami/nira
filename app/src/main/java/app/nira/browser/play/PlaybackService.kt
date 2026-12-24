package app.nira.browser.play

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.nira.browser.PlayerActivity
import app.nira.browser.download.SubtitlePicker
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** Owns the player for saved files, so sound goes on when the player screen is gone. Android draws the controls. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_LOCAL).build()
        // Thai if the video has it, else English.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setPreferredTextLanguages(SubtitlePicker.FIRST, "en").build()
        val back = PendingIntent.getActivity(this, 3, Intent(this, PlayerActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(back).setCallback(Files()).build()
        running = true
    }

    override fun onGetSession(info: MediaSession.ControllerInfo) = session.takeIf { info.packageName == packageName || info.isTrusted }

    override fun onDestroy() {
        running = false
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }

    private inner class Files : MediaSession.Callback {
        /** A file's address doesn't travel with the request, only its id; here they are the same thing. */
        override fun onAddMediaItems(session: MediaSession, who: MediaSession.ControllerInfo, items: List<MediaItem>): ListenableFuture<List<MediaItem>> =
            if (who.packageName != packageName) Futures.immediateFailedFuture(UnsupportedOperationException())
            else Futures.immediateFuture(items.map { it.buildUpon().setUri(it.mediaId).build() })
    }

    companion object { @Volatile var running = false; private set }
}
