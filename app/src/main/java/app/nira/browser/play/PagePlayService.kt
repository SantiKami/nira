package app.nira.browser.play

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import android.os.PowerManager
import app.nira.browser.MainActivity
import app.nira.browser.R
import app.nira.browser.download.PageInfo
import app.nira.browser.web.Tab
import app.nira.browser.web.UrlTools
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps a web page playing after the app is left, with play and pause in the notification and on the lock screen. */
class PagePlayService : Service() {
    private val scope: CoroutineScope = MainScope()
    private lateinit var session: MediaSession
    private val cpu by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nira:page").apply { setReferenceCounted(false) } }
    private var playing = true
    private var quiet = 0
    /** Also while the app is back in front and the page still has to load the song that sounds. */
    private var page: Tab? = null
    private var ahead: Ahead? = null
    private var watching: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        service = this
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.note_playing), NotificationManager.IMPORTANCE_LOW))
        session = MediaSession(this, "Nira page").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = set(true)
                override fun onPause() = set(false)
                override fun onStop() = end()
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTE_ID, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        when (intent?.action) {
            PLAY -> set(true)
            PAUSE -> set(false)
            STOP -> end()
            else -> {
                val t = tab
                if (t == null) stopSelf() else {
                    if (page !== t) { ahead?.release(); page = t; ahead = Ahead(this, scope, t) { playing = ahead?.now == null || ahead!!.wantsToPlay; show() } }
                    playing = ahead?.now == null || ahead!!.wantsToPlay
                    quiet = 0
                    t.playsAlone(false); ahead?.share()
                    show(); watching?.cancel(); watching = scope.launch { watch() }
                }
            }
        }
        return START_NOT_STICKY
    }

    /** Follows what the page does by itself, and lets go once it has been silent for a while. */
    private suspend fun watch() {
        while (true) {
            val page = tab ?: return end()
            val ahead = ahead ?: return end()
            // Between two songs a page is silent too, on YouTube for 15 seconds and more. If the phone fell asleep then, the next one would wait for it to wake.
            if (quiet < BETWEEN) cpu.acquire(4 * STEP) else if (cpu.isHeld) cpu.release()
            val left = ahead.look()
            if (left != null && left <= STEP) {
                delay(left)
                // Moved back or paused in the meantime? Then it isn't over.
                if ((page.song()?.second ?: STEP) < 1000) ahead.takeOver()
                continue
            }
            delay(STEP)
            if (ahead.now != null) {
                quiet = if (ahead.wantsToPlay) 0 else quiet + 1
                if (quiet * STEP > PATIENCE) return end()
            } else page.askPlaying { now ->
                quiet = if (now) 0 else quiet + 1
                if (now != playing) { playing = now; show() }
                if (quiet * STEP > PATIENCE) end()
            }
        }
    }

    /** The app is in front again: the page opens the song that sounds, and takes over once it plays. */
    private suspend fun comeBack(ahead: Ahead) {
        val page = page ?: return stopSelf()
        val paused = !ahead.wantsToPlay
        page.playsAlone(true)
        var opened = ahead.openPage()
        var idle = 0
        while (true) {
            delay(300)
            // Paused, and the page doesn't play either: a minute is enough.
            idle = if (ahead.wantsToPlay) 0 else idle + 1
            if (idle > 200) break
            val now = ahead.now
            // Opened something else, or the page got the song back already: whatever it does now is right.
            if (now == null || PageInfo.videoId(page.url) != opened?.id) break
            if (now != opened) { opened = ahead.openPage(); continue }
            val there = page.song()?.first ?: continue
            if (there.id != now.id) continue
            if (now.loop) page.loopList()
            if (paused) page.pauseMedia() else {
                // The sound here goes on until the page is where the song is and has loaded enough.
                page.unmute(false); page.seek(ahead.seconds)
                for (i in 1..60) { delay(200); if (page.flowing()) break }
                page.unmute()
            }
            break
        }
        page.playsAlone(false)
        stopSelf()
    }

    private fun set(on: Boolean) {
        val page = page ?: return end()
        if (ahead?.now != null) ahead!!.play(on) else if (on) page.playMedia() else page.pauseMedia()
        playing = on
        // Paused by hand: nothing is coming that the phone should stay awake for.
        quiet = if (on) 0 else BETWEEN
        if (!on && cpu.isHeld) cpu.release()
        show()
    }

    private fun end() {
        page?.run { pauseMedia(); rest() }
        stopSelf()
    }

    override fun onDestroy() {
        tab = null
        service = null
        ahead?.release()
        scope.cancel()
        session.release()
        if (cpu.isHeld) cpu.release()
        super.onDestroy()
    }

    private fun show() {
        val page = page ?: return
        session.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title()).putString(MediaMetadata.METADATA_KEY_ARTIST, UrlTools.host(page.url)).build())
        session.setPlaybackState(
            PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP)
                .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .addCustomAction(STOP, getString(R.string.close), R.drawable.ic_stop).build(),
        )
        getSystemService(NotificationManager::class.java).notify(NOTE_ID, note())
    }

    private fun title() = ahead?.title ?: page?.title.orEmpty()

    private fun note(): Notification {
        fun button(icon: Int, label: Int, action: String) = Notification.Action.Builder(
            Icon.createWithResource(this, icon), getString(label),
            PendingIntent.getService(this, action.hashCode(), Intent(this, PagePlayService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE),
        ).build()
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title().ifBlank { getString(R.string.app_name) }).setContentText(page?.let { UrlTools.host(it.url) })
            .setContentIntent(PendingIntent.getActivity(this, 4, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .addAction(if (playing) button(R.drawable.ic_pause, R.string.pause, PAUSE) else button(R.drawable.ic_play, R.string.play, PLAY))
            .addAction(button(R.drawable.ic_stop, R.string.close, STOP))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1))
            .setOngoing(playing).setVisibility(Notification.VISIBILITY_PUBLIC).setCategory(Notification.CATEGORY_TRANSPORT).build()
    }

    companion object {
        private const val CHANNEL = "playing"
        private const val NOTE_ID = 2
        private const val STEP = 3_000L
        private const val PATIENCE = 5 * 60_000L
        /** Steps of silence that can still be the wait for the next song: a minute and a half. */
        private const val BETWEEN = 30
        private const val PLAY = "play"
        private const val PAUSE = "pause"
        private const val STOP = "stop"

        /** The page being kept alive, or null when none is. */
        var tab: Tab? = null; private set
        private var service: PagePlayService? = null

        /** True while a song of this page sounds without the page. */
        fun carries(page: Tab) = service?.run { this.page === page && ahead?.now != null } == true

        fun keep(context: Context, page: Tab) {
            tab = page
            context.startForegroundService(Intent(context, PagePlayService::class.java))
        }

        /** Back on screen: the page looks after itself again. */
        fun back(context: Context) {
            if (tab == null) return
            tab = null
            val s = service
            val ahead = s?.ahead
            if (ahead?.now == null) return halt(context)
            s.watching?.cancel()
            s.watching = s.scope.launch { s.comeBack(ahead) }
        }

        /** This page is going away. */
        fun stop(context: Context, page: Tab) { if (tab === page || service?.page === page) { tab = null; halt(context) } }

        private fun halt(context: Context) { context.stopService(Intent(context, PagePlayService::class.java)) }
    }
}
