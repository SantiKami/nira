package app.nira.browser

import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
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
        view = PlayerView(this).apply { setShowNextButton(false); setShowPreviousButton(false); setShowSubtitleButton(true); controllerShowTimeoutMs = 2500 }
        val top = topBar()
        setContentView(FrameLayout(this).apply { addView(view); addView(top, FrameLayout.LayoutParams(-1, -2)) })
        view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { top.visibility = it })
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, view).run {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        onBackPressedDispatcher.addCallback(this) { leave() }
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
            Toast.makeText(this@PlayerActivity, R.string.file_gone, Toast.LENGTH_LONG).show()
            finish()
        }
        override fun onMediaMetadataChanged(data: MediaMetadata) { name.text = data.title }
    }

    private fun load() {
        val p = player ?: return
        val file = wanted?.data?.toString()
        // Opened from the notification, or the same file again: just carry on.
        if (file != null && p.currentMediaItem?.mediaId != file) {
            p.setMediaItem(MediaItem.Builder().setMediaId(file).setMediaMetadata(MediaMetadata.Builder().setTitle(wanted?.getStringExtra("title")).build()).build())
            p.prepare()
        }
        if (file != null) p.play()
        wanted = null
        if (p.currentMediaItem == null) finish() else name.text = p.mediaMetadata.title
    }

    /** Nobody sees the picture in the background, so don't spend battery on it. */
    private fun showPicture(p: Player, on: Boolean) {
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !on).build()
    }

    private fun hasPicture() = player?.currentTracks?.isTypeSupported(C.TRACK_TYPE_VIDEO) == true

    /** Back: a video is over, a song goes on. */
    private fun leave() { goOn = !hasPicture(); finish() }

    override fun onUserLeaveHint() {
        val size = player?.videoSize ?: return
        if (!isFinishing && player?.isPlaying == true && size.width > 0 && size.height > 0) {
            val ratio = Rational(size.width, size.height).let { if (it.toFloat() > 2.39f) Rational(239, 100) else if (it.toFloat() < 0.42f) Rational(100, 238) else it }
            runCatching { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(ratio).build()) }
        }
    }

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
        fun play(context: Context, job: Job) {
            val uri = job.uri ?: return
            context.startActivity(Intent(context, PlayerActivity::class.java).setData(Uri.parse(uri)).putExtra("title", job.title))
        }
    }
}
