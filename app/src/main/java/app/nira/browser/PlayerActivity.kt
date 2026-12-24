package app.nira.browser

import androidx.media3.common.util.RepeatModeUtil
import androidx.media3.common.Timeline
import app.nira.browser.data.Repeat
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.util.Rational
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.PlayerView
import app.nira.browser.download.Job
import app.nira.browser.download.SubtitlePicker
import app.nira.browser.play.PlaybackService
import com.google.common.util.concurrent.ListenableFuture

/**
 * The screen for a saved file. The player itself lives in [PlaybackService].
 * Home shrinks a video to a small window; a locked screen or the headphones button leaves just the sound.
 */
@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {
    private lateinit var view: PlayerView
    private lateinit var name: TextView
    private var pending: ListenableFuture<MediaController>? = null
    private var player: MediaController? = null
    /** The file asked for, until the player has been told. */
    private var wanted: Intent? = null
    private var goOn = false

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        view = PlayerView(this).apply { setShowSubtitleButton(true); setRepeatToggleModes(RepeatModeUtil.REPEAT_TOGGLE_MODE_ALL or RepeatModeUtil.REPEAT_TOGGLE_MODE_ONE); controllerShowTimeoutMs = 2500 }
        val top = topBar()
        setContentView(FrameLayout(this).apply { addView(view); addView(top, FrameLayout.LayoutParams(-1, -2)) })
        view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { top.visibility = it })
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, view).run {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        onBackPressedDispatcher.addCallback(this) { leave() }
        ContextCompat.registerReceiver(this, windowTaps, IntentFilter().apply { addAction(PLAY_PAUSE); addAction(HIDE) }, ContextCompat.RECEIVER_NOT_EXPORTED)
        if (saved == null) wanted = intent
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); wanted = intent; load() }

    private fun topBar(): View {
        val dp = resources.displayMetrics.density
        fun button(icon: Int, label: Int, run: () -> Unit) = ImageButton(this).apply {
            setImageResource(icon); contentDescription = getString(label); background = null
            layoutParams = LinearLayout.LayoutParams((48 * dp).toInt(), (48 * dp).toInt()); setOnClickListener { run() }
        }
        name = TextView(this).apply { textSize = 16f; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setTextColor(android.graphics.Color.WHITE); layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        return LinearLayout(this).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(button(R.drawable.ic_back, R.string.back) { leave() })
            addView(name)
            addView(button(R.drawable.ic_listen, R.string.listen_only) { goOn = true; finish() })
            ViewCompat.setOnApplyWindowInsetsListener(this) { v, all ->
                all.getInsets(WindowInsetsCompat.Type.displayCutout()).let { v.setPadding(it.left, it.top, it.right, 0) }; all
            }
        }
    }

    override fun onStart() {
        super.onStart()
        goOn = false
        val coming = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        pending = coming
        coming.addListener({
            if (pending !== coming) return@addListener
            player = runCatching { coming.get() }.getOrNull()?.also {
                it.addListener(watcher)
                showPicture(it, true)
                view.player = it
            }
            load()
        }, ContextCompat.getMainExecutor(this))
    }

    private val watcher = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            // In a list the service moves on to the next one.
            if ((player?.mediaItemCount ?: 0) > 1) return
            Toast.makeText(this@PlayerActivity, R.string.file_gone, Toast.LENGTH_LONG).show()
            finish()
        }
        override fun onRepeatModeChanged(mode: Int) {
            // A choice made while a list plays is kept for the lists.
            if ((player?.mediaItemCount ?: 0) > 1) nira.settings.repeat = when (mode) { Player.REPEAT_MODE_ALL -> Repeat.ALL; Player.REPEAT_MODE_ONE -> Repeat.ONE; else -> Repeat.OFF }
        }
        override fun onPlayWhenReadyChanged(on: Boolean, reason: Int) {
            if (isInPictureInPictureMode) setPictureInPictureParams(PictureInPictureParams.Builder().setActions(windowButtons()).build())
        }
        override fun onTimelineChanged(timeline: Timeline, reason: Int) = listButtons()
        override fun onMediaMetadataChanged(data: MediaMetadata) { name.text = data.title }
    }

    private fun load() {
        val p = player ?: return
        val list = wanted?.getStringArrayExtra("list")
        if (list != null) {
            val jobs = list.mapNotNull(nira.downloads::get).filter { it.uri != null }
            val at = jobs.indexOfFirst { it.id == wanted?.getStringExtra("at") }.coerceAtLeast(0)
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setPreferredTextLanguages(nira.settings.subLang, "en").build()
            p.setMediaItems(jobs.map { item(it.uri!!, it.title) }, at, 0)
            p.shuffleModeEnabled = wanted?.getBooleanExtra("mix", false) == true
            p.repeatMode = when (nira.settings.repeat) { Repeat.ALL -> Player.REPEAT_MODE_ALL; Repeat.ONE -> Player.REPEAT_MODE_ONE; Repeat.OFF -> Player.REPEAT_MODE_OFF }
            p.prepare()
            p.play()
            wanted = null
        }
        listButtons()
        val file = wanted?.data?.toString()
        // Opened from the notification, or the same file again: just carry on.
        if (file != null && (p.currentMediaItem?.mediaId != file || p.mediaItemCount > 1)) {
            val languages = listOfNotNull(wanted?.getStringExtra("sub"), nira.settings.subLang, "en").distinct()
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setPreferredTextLanguages(*languages.toTypedArray()).build()
            p.setMediaItem(item(file, wanted?.getStringExtra("title")))
            // One file ends when it ends. Only now: while the list is still there, this would count as a choice for the lists.
            p.repeatMode = Player.REPEAT_MODE_OFF
            p.shuffleModeEnabled = false
            p.prepare()
        }
        if (file != null) p.play()
        wanted = null
        if (p.currentMediaItem == null) finish() else name.text = p.mediaMetadata.title
    }

    private fun item(file: String, title: String?) = MediaItem.Builder().setMediaId(file).setMediaMetadata(MediaMetadata.Builder().setTitle(title).build()).build()

    private fun listButtons() {
        val several = (player?.mediaItemCount ?: 0) > 1
        view.setShowNextButton(several); view.setShowPreviousButton(several); view.setShowShuffleButton(several)
    }

    /** Nobody sees the picture in the background, so don't spend battery on it. */
    private fun showPicture(p: Player, on: Boolean) {
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !on).build()
    }

    private fun hasPicture() = player?.currentTracks?.isTypeSupported(C.TRACK_TYPE_VIDEO) == true

    /** Back: a video is over; a song or a whole list goes on. */
    private fun leave() { goOn = !hasPicture() || (player?.mediaItemCount ?: 0) > 1; finish() }

    override fun onUserLeaveHint() {
        val size = player?.videoSize ?: return
        if (!isFinishing && player?.isPlaying == true && size.width > 0 && size.height > 0) {
            val ratio = Rational(size.width, size.height).let { if (it.toFloat() > 2.39f) Rational(239, 100) else if (it.toFloat() < 0.42f) Rational(100, 238) else it }
            runCatching { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(ratio).setActions(windowButtons()).build()) }
        }
    }

    /** For the small window. Buttons of our own replace Android's, so play and pause have to be among them. */
    private fun windowButtons(): List<RemoteAction> {
        fun button(icon: Int, label: Int, what: String, id: Int) = RemoteAction(Icon.createWithResource(this, icon), getString(label), getString(label),
            PendingIntent.getBroadcast(this, id, Intent(what).setPackage(packageName), PendingIntent.FLAG_IMMUTABLE))
        val going = player?.playWhenReady == true
        return listOfNotNull(
            button(if (going) R.drawable.ic_pause else R.drawable.ic_play, if (going) R.string.pause else R.string.play, PLAY_PAUSE, 11),
            // Without background play there would be nothing left after hiding.
            if (nira.settings.playOn) button(R.drawable.ic_hide, R.string.hide_window, HIDE, 12) else null,
        )
    }

    private val windowTaps = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                PLAY_PAUSE -> player?.let { if (it.playWhenReady) it.pause() else it.play() }
                // The window goes, the sound stays; the notification brings the picture back.
                HIDE -> { goOn = true; finish() }
            }
        }
    }

    override fun onDestroy() { unregisterReceiver(windowTaps); super.onDestroy() }

    override fun onPictureInPictureModeChanged(inPip: Boolean, config: Configuration) {
        super.onPictureInPictureModeChanged(inPip, config)
        view.useController = !inPip
        // The small window was closed rather than enlarged: that means stop.
        if (!inPip && lifecycle.currentState == Lifecycle.State.CREATED) { finish() }
    }

    override fun onStop() {
        super.onStop()
        view.player = null
        player?.let { p ->
            p.removeListener(watcher)
            when {
                nira.settings.playOn && (goOn || !isFinishing) -> if (!isChangingConfigurations) showPicture(p, false)
                isFinishing -> { p.stop(); p.clearMediaItems() }
                else -> p.pause()
            }
        }
        player = null
        pending?.let(MediaController::releaseFuture)
        pending = null
    }

    companion object {
        private const val PLAY_PAUSE = "app.nira.browser.PLAY_PAUSE"
        private const val HIDE = "app.nira.browser.HIDE"

        /** @param mix in a random order; [at] is still the first. */
        fun playAll(context: Context, jobs: List<Job>, at: Int, mix: Boolean) {
            val first = jobs.getOrNull(at) ?: return
            context.startActivity(Intent(context, PlayerActivity::class.java).putExtra("list", jobs.map { it.id }.toTypedArray()).putExtra("at", first.id).putExtra("mix", mix))
        }

        fun play(context: Context, job: Job) {
            val uri = job.uri ?: return
            context.startActivity(Intent(context, PlayerActivity::class.java).setData(Uri.parse(uri)).putExtra("title", job.title).putExtra("sub", SubtitlePicker.first(job.subs)))
        }
    }
}
