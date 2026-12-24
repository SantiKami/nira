package app.nira.browser.download

import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import app.nira.browser.data.Db
import app.nira.browser.nira
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.UUID

/** The list of downloads. [DownloadService] does the work while this keeps the truth. */
class Downloads(private val context: Context, private val db: Db) {
    private val list = MutableStateFlow(
        // Whatever was running when the phone closed the app waits for [carryOn].
        db.jobs().map { if (it.active) it.copy(state = JobState.QUEUED, speed = 0, finishing = false) else it },
    )
    val jobs: StateFlow<List<Job>> = list

    fun get(id: String) = list.value.firstOrNull { it.id == id }
    fun dir(id: String) = File(context.getExternalFilesDir(null) ?: context.filesDir, "work/$id")

    fun add(source: String, title: String, kind: Kind, thumb: String? = null, height: Int = 0, audio: String = "m4a", referer: String? = null, total: Long = 0, mime: String? = null, subs: String? = null): Job {
        val job = Job(UUID.randomUUID().toString(), source, title, kind, thumb, height, audio, referer, total = total, mime = mime, subs = subs)
        db.save(job)
        list.update { listOf(job) + it }
        wake()
        return job
    }

    /** @param persist false for the many small progress updates. */
    fun change(id: String, persist: Boolean = true, f: (Job) -> Job) {
        list.update { all -> all.map { if (it.id == id) f(it) else it } }
        if (persist) get(id)?.let(db::save)
    }

    fun pause(id: String) {
        change(id) { if (it.active) it.copy(state = JobState.PAUSED, speed = 0, finishing = false) else it }
        context.nira.media.stop(id)
    }

    fun resume(id: String) {
        change(id) { if (it.state == JobState.PAUSED || it.state == JobState.FAILED) it.copy(state = JobState.QUEUED, error = null) else it }
        wake()
    }

    /** @param withFile also deletes the finished video or song. */
    fun remove(id: String, withFile: Boolean) {
        val job = get(id) ?: return
        list.update { all -> all.filterNot { it.id == id } }
        db.deleteJob(id)
        context.nira.playlists.refresh()
        context.nira.media.stop(id)
        dir(id).deleteRecursively()
        if (withFile) job.uri?.let { runCatching { context.contentResolver.delete(Uri.parse(it), null, null) } }
    }

    /** Goes on with what was cut off. Android allows this only while the app is on screen. */
    fun carryOn() { if (list.value.any { it.state == JobState.QUEUED }) wake() }

    private fun wake() = ContextCompat.startForegroundService(context, DownloadService.intent(context))
}
