package app.nira.browser.download

import android.media.MediaFormat
import android.media.MediaExtractor
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Environment
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.WebSettings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.nira.browser.MainActivity
import app.nira.browser.R
import app.nira.browser.nira
import app.nira.browser.web.LeaveRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = HashSet<String>()
    private val downloads get() = nira.downloads
    private val notes by lazy { getSystemService(NotificationManager::class.java) }
    private var lastNote = 0L
    /** With the screen off the phone would fall asleep in the middle of a file. Held only while something is being saved. */
    private val cpu by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nira:download").apply { setReferenceCounted(false) } }
    /** 0 until Android has seen startForeground(); stopping before that would crash. */
    @Volatile private var lastStart = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notes.createNotificationChannel(NotificationChannel(ACTIVE, getString(R.string.note_active), NotificationManager.IMPORTANCE_LOW))
        notes.createNotificationChannel(NotificationChannel(FINISHED, getString(R.string.note_finished), NotificationManager.IMPORTANCE_DEFAULT))
        // Pausing, removing or adding changes the list, and every change may free or fill a slot.
        scope.launch { downloads.jobs.collect { pump() } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(this, NOTE_ID, activeNote(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        lastStart = startId
        intent?.getStringExtra(PAUSE)?.let { downloads.pause(it) }
        pump()
        return START_NOT_STICKY
    }

    /** Android 15 ends this kind of service after six hours a day: pause neatly instead of crashing. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        downloads.jobs.value.filter { it.active }.forEach { downloads.pause(it.id) }
        stopSelf()
    }

    override fun onDestroy() { scope.cancel(); cpu.release(); super.onDestroy() }

    @Synchronized
    private fun pump() {
        val all = downloads.jobs.value
        for (job in all.asReversed()) {
            if (running.size >= PARALLEL) break
            if (job.state == JobState.QUEUED && job.id !in running) {
                running += job.id
                scope.launch {
                    try { work(job.id) } finally {
                        if (downloads.get(job.id) == null) downloads.dir(job.id).deleteRecursively()
                        synchronized(this@DownloadService) { running -= job.id }
                        pump()
                    }
                }
            }
        }
        if (running.isEmpty()) cpu.release() else if (!cpu.isHeld) cpu.acquire(6 * 3_600_000L)
        if (lastStart == 0) return
        if (running.isEmpty() && all.none { it.state == JobState.QUEUED }) {
            // With the id, a start that is already on its way keeps the service alive.
            if (stopSelfResult(lastStart)) ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } else {
            val now = System.currentTimeMillis()
            if (now - lastNote > 900) { lastNote = now; notes.notify(NOTE_ID, activeNote()) }
        }
    }

    private fun work(id: String) {
        val job = downloads.get(id) ?: return
        if (nira.settings.wifiOnly && getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered) {
            downloads.change(id) { it.copy(state = JobState.PAUSED, error = WIFI) }
            return
        }
        downloads.change(id) { if (it.state == JobState.QUEUED) it.copy(state = JobState.RUNNING, error = null) else it }
        for (turn in 1..TURNS) {
            try { return save(id, job) } catch (e: Throwable) {
                if (e is CancellationException) throw e
                // Paused or removed on purpose: that's not a failure.
                if (downloads.get(id)?.state != JobState.RUNNING) return
                android.util.Log.w("Nira", "download failed, turn $turn", e)
                val why = Trouble.from(e.message)
                // A lost connection comes back; what is here already stays, and nobody has to press anything.
                if (why == Trouble.OFFLINE && turn < TURNS) {
                    downloads.change(id) { it.copy(speed = 0, finishing = false) }
                    if (waitForNetwork(id, turn)) continue
                    if (downloads.get(id)?.state != JobState.RUNNING) return
                }
                downloads.change(id) { it.copy(state = JobState.FAILED, speed = 0, finishing = false, error = why.name) }
                return
            }
        }
    }

    /** @return false when there was still no network after half an hour, or the download was paused. */
    private fun waitForNetwork(id: String, turn: Int): Boolean {
        val net = getSystemService(ConnectivityManager::class.java)
        val start = SystemClock.elapsedRealtime()
        while (SystemClock.elapsedRealtime() - start < 30 * 60_000) {
            Thread.sleep(2000)
            if (downloads.get(id)?.state != JobState.RUNNING) return false
            val online = net.getNetworkCapabilities(net.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            if (online && SystemClock.elapsedRealtime() - start > turn * 4000L) return true
        }
        return false
    }

    private fun save(id: String, job: Job) {
        val dir = downloads.dir(id)
        var shown = 0L
        val file = if (job.kind == Kind.FILE) fetchFile(job, dir) else nira.media.fetch(job, dir, { downloads.get(id)?.state == JobState.RUNNING }) { p ->
            // yt-dlp reports far more often than anyone can read.
            val now = System.nanoTime()
            if (p != null && now - shown < 300_000_000) return@fetch
            shown = now
            report(id, p?.done, p?.total, p?.speed ?: 0, finishing = p == null)
            // Paused before the tool had started: stop it now.
            if (downloads.get(id)?.state != JobState.RUNNING) nira.media.stop(id)
        }
        if (downloads.get(id)?.state != JobState.RUNNING) return
        downloads.change(id, persist = false) { it.copy(finishing = true, speed = 0) }
        val size = file.length()
        // Sites may refuse a language they had listed; remember what is really in there.
        val subs = job.subs?.let { SubtitlePicker.arrived(it, runCatching { textTracks(file) }.getOrDefault(emptyList())) }
        val (uri, mime) = publish(job, file)
        dir.deleteRecursively()
        downloads.change(id) {
            it.copy(state = JobState.DONE, finishing = false, uri = uri.toString(), mime = mime, subs = subs, done = size, total = size, at = System.currentTimeMillis())
        }
        downloads.get(id)?.let(::finishedNote)
    }

    private fun textTracks(file: File): List<String> {
        val m = MediaExtractor()
        try {
            m.setDataSource(file.path)
            return (0 until m.trackCount).map(m::getTrackFormat).filter { f -> f.getString(MediaFormat.KEY_MIME).orEmpty().let { it.startsWith("text/") || it == "application/x-subrip" } }
                .mapNotNull { it.getString(MediaFormat.KEY_LANGUAGE) }.distinct()
        } finally { m.release() }
    }

    private fun report(id: String, done: Long?, total: Long?, speed: Long, finishing: Boolean = false) = downloads.change(id, persist = false) {
        it.copy(done = done ?: it.done, total = total?.takeIf { t -> t > 0 } ?: it.total, speed = speed, finishing = finishing)
    }

    /** @param from where to start; null for a site that doesn't understand the question */
    private fun connect(url: String, job: Job, from: Long?) = (URL(url).openConnection() as HttpURLConnection).also { c ->
        c.instanceFollowRedirects = false
        c.connectTimeout = 20_000
        c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", WebSettings.getDefaultUserAgent(this))
        c.setRequestProperty("Accept-Encoding", "identity")
        job.referer?.let { c.setRequestProperty("Referer", it) }
        CookieManager.getInstance().getCookie(url)?.let { c.setRequestProperty("Cookie", it) }
        from?.let { c.setRequestProperty("Range", "bytes=$it-") }
    }

    /** Ordinary files (PDF, ZIP, pictures…): plain HTTP that can continue after a break, over several connections if the site allows. */
    private fun fetchFile(job: Job, dir: File): File {
        dir.mkdirs()
        val file = File(dir, "file.part")
        val list = File(dir, "file.pieces")
        var url = job.source
        var parts = true
        repeat(8) {
            val pieces = list.exists()
            val have = if (pieces) 0 else file.length()
            val c = connect(url, job, have.takeIf { parts })
            try {
                val code = c.responseCode
                if (code in 300..399 && code != 304) { url = URL(URL(url), c.getHeaderField("Location")).toString(); return@repeat }
                if (code == 416) { if (have > 0) return file; parts = false; return@repeat }
                check(code in 200..299) { "HTTP $code" }
                // A link that said "PDF" but turns out to be an app is not saved.
                check(!LeaveRules.isAppFile(url, c.contentType?.substringBefore(';'), job.title) || job.mime == APP_MIME) { "app_file" }
                val all = if (code == 206) Pieces.total(c) else 0
                if (have == 0L && all >= Pieces.WORTH && (pieces || nira.settings.connections > 1)) {
                    Pieces(file, list, all, c.getHeaderField("ETag") ?: c.getHeaderField("Last-Modified")) { from, _ -> connect(url, job, from) }
                        .fetch(nira.settings.connections, c, { downloads.get(job.id)?.state == JobState.RUNNING }, Pieces.speed { done, speed -> report(job.id, done, all, speed) })
                    return file
                }
                list.delete()
                val offset = if (code == 206) have else 0
                val total = c.contentLengthLong.let { if (it > 0) it + offset else 0 }
                RandomAccessFile(file, "rw").use { out ->
                    out.setLength(offset); out.seek(offset)
                    var done = offset; var mark = System.nanoTime(); var markDone = done
                    val buffer = ByteArray(64 * 1024)
                    c.inputStream.use { input ->
                        while (true) {
                            if (downloads.get(job.id)?.state != JobState.RUNNING) error("stopped")
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n); done += n
                            val dt = System.nanoTime() - mark
                            if (dt > 400_000_000) { report(job.id, done, total, (done - markDone) * 1_000_000_000 / dt); mark = System.nanoTime(); markDone = done }
                        }
                    }
                    check(total == 0L || done == total) { "connection closed early" }
                }
                return file
            } finally { c.disconnect() }
        }
        error("too many redirects")
    }

    /** Hands the finished file to the phone's gallery, music or Downloads folder. No storage permission needed. */
    private fun publish(job: Job, file: File): Pair<Uri, String> {
        val ext = if (job.kind == Kind.FILE) job.title.substringAfterLast('.', "") else file.extension
        val mime = if (job.kind == Kind.FILE) job.mime?.takeIf { '/' in it } ?: FileNames.mime(ext) else FileNames.mime(ext)
        val (collection, folder) = when {
            job.kind == Kind.VIDEO && mime.startsWith("video/") -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_MOVIES
            job.kind != Kind.FILE && mime.startsWith("audio/") -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_MUSIC
            else -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_DOWNLOADS
        }
        val name = if (job.kind == Kind.FILE) FileNames.clean(job.title) else FileNames.clean(job.title) + "." + ext
        val uri = checkNotNull(contentResolver.insert(collection, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/Nira")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        })) { "storage refused the file" }
        try {
            checkNotNull(contentResolver.openOutputStream(uri)).use { out -> file.inputStream().use { it.copyTo(out, 256 * 1024) } }
            contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            contentResolver.delete(uri, null, null)
            throw e
        }
        return uri to mime
    }

    private fun openList() = PendingIntent.getActivity(
        this, 1, Intent(this, MainActivity::class.java).setAction(MainActivity.SHOW_DOWNLOADS), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun activeNote(): Notification {
        val active = downloads.jobs.value.filter { it.active }
        val now = active.firstOrNull { it.state == JobState.RUNNING }
        return NotificationCompat.Builder(this, ACTIVE).setSmallIcon(R.drawable.ic_notify).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(openList())
            .setContentTitle(if (active.size > 1) resources.getQuantityString(R.plurals.downloading_n, active.size, active.size) else now?.title ?: getString(R.string.preparing))
            .setContentText(now?.let { if (it.finishing) getString(R.string.finishing) else it.fraction?.let { f -> "${(f * 100).toInt()}%" } })
            .setProgress(100, ((now?.fraction ?: 0f) * 100).toInt(), now?.fraction == null || now.finishing)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .apply {
                if (now != null && active.size == 1) addAction(0, getString(R.string.pause),
                    PendingIntent.getService(this@DownloadService, 2, intent(this@DownloadService).putExtra(PAUSE, now.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            }.build()
    }

    private fun finishedNote(job: Job) = notes.notify(
        job.id.hashCode(),
        NotificationCompat.Builder(this, FINISHED).setSmallIcon(R.drawable.ic_notify).setContentTitle(getString(R.string.saved)).setContentText(job.title)
            .setAutoCancel(true).setContentIntent(openList()).build(),
    )

    companion object {
        const val APP_MIME = "application/vnd.android.package-archive"
        const val WIFI = "WIFI"
        private const val PARALLEL = 2
        private const val TURNS = 6
        private const val NOTE_ID = 1
        private const val ACTIVE = "active"
        private const val FINISHED = "finished"
        private const val PAUSE = "pause"
        fun intent(context: Context) = Intent(context, DownloadService::class.java)
    }
}
