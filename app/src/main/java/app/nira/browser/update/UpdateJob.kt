package app.nira.browser.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import androidx.core.app.NotificationCompat
import app.nira.browser.MainActivity
import app.nira.browser.NiraApp
import app.nira.browser.R
import app.nira.browser.nira
import app.nira.browser.play.PagePlayService
import app.nira.browser.play.PlaybackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Once a day, with some battery left: everything here that grows old. Mobile data will do, but then less often. */
class UpdateJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            val ok = refresh(nira)
            if (nira.appUpdate.ready != null) {
                // Agreed to once: from then on it happens by itself, while the app isn't in use.
                val busy = nira.onScreen || PlaybackService.running || PagePlayService.tab != null || nira.downloads.jobs.value.any { it.active }
                if (busy || !nira.appUpdate.allowed) tell(nira)
                else runCatching { nira.appUpdate.install() }.onFailure { android.util.Log.w("Nira", "install", it); tell(nira) }
            }
            jobFinished(params, !ok)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = true
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        private const val ID = 2
        /** The job of version 1.1, which waited for Wi-Fi; a phone without any never got an update. */
        private const val OLD_ID = 1
        private const val DAY = 24 * 3_600_000L

        fun schedule(context: Context) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            jobs.cancel(OLD_ID)
            if (!context.nira.settings.autoUpdate) return jobs.cancel(ID)
            if (jobs.getPendingJob(ID) != null) return
            jobs.schedule(JobInfo.Builder(ID, ComponentName(context, UpdateJob::class.java)).setPeriodic(DAY)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setRequiresBatteryNotLow(true).setPersisted(true).build())
        }

        fun tell(context: Context) {
            val release = context.nira.appUpdate.ready ?: return
            val notes = context.getSystemService(NotificationManager::class.java)
            notes.createNotificationChannel(NotificationChannel("updates", context.getString(R.string.note_updates), NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(context, 5, Intent(context, MainActivity::class.java).setAction(MainActivity.SHOW_SETTINGS), PendingIntent.FLAG_IMMUTABLE)
            notes.notify(3, NotificationCompat.Builder(context, "updates").setSmallIcon(R.drawable.ic_notify).setContentTitle(context.getString(R.string.update_ready, release.name))
                .setContentText(release.notes.ifEmpty { context.getString(R.string.update_tap) }).setAutoCancel(true).setOnlyAlertOnce(true).setContentIntent(open).build())
        }

        /** Mobile data costs money: wait three times as long. An hour is taken off, as Android doesn't run jobs on the minute. */
        fun due(now: Long, last: Long, days: Int, metered: Boolean) = now - last > days * DAY * (if (metered) 3 else 1) - 3_600_000L

        /** Each part on its own: one that fails doesn't hold up the others. */
        fun refresh(app: NiraApp): Boolean {
            val now = System.currentTimeMillis()
            val metered = app.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
            if (metered && app.settings.wifiOnly) return true
            fun part(due: Boolean, work: () -> Unit) = !due || runCatching(work).onFailure { android.util.Log.w("Nira", "auto update", it) }.isSuccess
            val lists = part(due(now, app.settings.shieldsUpdatedAt, 3, metered)) { app.shields.update() }
            // Never swap the tool while it is working.
            val tool = part(due(now, app.settings.toolCheckedAt, 2, metered) && app.downloads.jobs.value.none { it.active }) { app.media.update() }
            val self = part(app.appUpdate.possible && due(now, app.settings.appCheckedAt, 1, metered)) { app.appUpdate.check(); app.settings.appCheckedAt = now }
            return lists && tool && self
        }
    }
}
