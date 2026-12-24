package app.nira.browser

import android.app.Activity
import android.app.Application
import android.os.Bundle
import app.nira.browser.data.Db
import app.nira.browser.data.Playlists
import app.nira.browser.data.Settings
import app.nira.browser.download.Downloads
import app.nira.browser.download.MediaTool
import app.nira.browser.shields.Shields
import app.nira.browser.update.AppUpdate
import app.nira.browser.update.UpdateJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class NiraApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var settings: Settings; private set
    lateinit var db: Db; private set
    lateinit var shields: Shields; private set
    lateinit var media: MediaTool; private set
    lateinit var downloads: Downloads; private set
    lateinit var playlists: Playlists; private set
    val appUpdate by lazy { AppUpdate(this) }
    /** Screens of ours that someone can see. */
    private var screens = 0
    val onScreen get() = screens > 0

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) { screens++ }
            override fun onActivityStopped(a: Activity) { screens-- }
            override fun onActivityCreated(a: Activity, b: Bundle?) = Unit
            override fun onActivityResumed(a: Activity) = Unit
            override fun onActivityPaused(a: Activity) = Unit
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
            override fun onActivityDestroyed(a: Activity) = Unit
        })
        settings = Settings(this)
        db = Db(this)
        shields = Shields(this, settings)
        media = MediaTool(this)
        downloads = Downloads(this, db)
        playlists = Playlists(db)
        scope.launch(Dispatchers.IO) { runCatching { shields.start() }.onFailure { android.util.Log.e("Nira", "shields", it) } }
        // Not while the first screen is being drawn. Unpacking the video tool takes long the first time, so before anyone waits for it.
        scope.launch(Dispatchers.IO) { delay(5000); UpdateJob.schedule(this@NiraApp); runCatching { media.prepare() } }
    }
}

val android.content.Context.nira get() = applicationContext as NiraApp
