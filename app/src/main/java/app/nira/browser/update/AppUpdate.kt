package app.nira.browser.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageInstaller.SessionParams
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.nira.browser.BuildConfig
import app.nira.browser.download.str
import app.nira.browser.nira
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** @param notes what changed, in the publisher's words. */
data class Release(val code: Long, val name: String, val notes: String, val url: String, val sha256: String, val size: Long) {
    companion object {
        /** null when there is nothing newer for this phone. */
        fun parse(json: JSONObject, have: Long, abis: List<String>, android: Int): Release? {
            val code = json.getLong("versionCode")
            if (code <= have || json.optInt("minSdk", 0) > android) return null
            val files = json.getJSONObject("apk")
            val file = abis.firstNotNullOfOrNull { files.optJSONObject(it) } ?: return null
            return Release(code, json.getString("versionName"), json.str("notes").orEmpty(), file.getString("url"), file.getString("sha256").lowercase(), file.optLong("size"))
        }
    }
}

/**
 * Newer versions of this app, from the one address built into it ([BuildConfig.UPDATE_URL]).
 * Only Nira itself can be installed this way: the file must carry the same name and the same signing key.
 */
class AppUpdate(private val context: Context, private val address: String = BuildConfig.UPDATE_URL) {
    /** Downloaded, checked and waiting for a tap. */
    var ready by mutableStateOf<Release?>(null); private set
    val possible get() = address.isNotEmpty()
    private val dir = File(context.filesDir, "update")
    private val file = File(dir, "nira.apk")

    val wrongKind get() = !android.os.Process.is64Bit() && Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()

    /** The name of a version that waits to be installed, also when it was found before the app was last closed. */
    val waiting: String? get() = ready?.name ?: context.nira.settings.appFound.split(' ', limit = 2).takeIf { it.size == 2 && (it[0].toLongOrNull() ?: 0) > BuildConfig.VERSION_CODE }?.get(1)

    /** Blocks. Returns the newer version once its file is here and has passed every check. */
    @Synchronized
    fun check(): Release? {
        if (!possible) return null
        val json = JSONObject(open(address) { it.inputStream.bufferedReader().readText() })
        // The file for old phones on a new one: Android warns about it and it is slow, so the right file counts as newer.
        val have = BuildConfig.VERSION_CODE.toLong() - if (wrongKind) 1 else 0
        val release = Release.parse(json, have, Build.SUPPORTED_ABIS.toList(), Build.VERSION.SDK_INT)
        val settings = context.nira.settings
        settings.appCheckedAt = System.currentTimeMillis()
        settings.appFound = release?.run { "$code $name" }.orEmpty()
        if (release == null) { dir.deleteRecursively(); ready = null; return null }
        if (!file.exists() || sha256(file) != release.sha256) {
            dir.mkdirs()
            open(release.url) { c -> c.inputStream.use { input -> file.outputStream().use { input.copyTo(it, 256 * 1024) } } }
        }
        try {
            check(sha256(file) == release.sha256) { "the file is not the one announced" }
            check(ours(file, release.code)) { "not signed by the maker of this app" }
        } catch (e: IllegalStateException) { file.delete(); throw e }
        ready = release
        return release
    }

    /** The person has let Nira install files: Android asks for this once, the first time. */
    val allowed get() = context.packageManager.canRequestPackageInstalls()

    /**
     * Android asks the person to agree, except where it already trusts Nira to update itself.
     */
    fun install() {
        val release = ready ?: return
        val installer = context.packageManager.packageInstaller
        val params = SessionParams(SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
            setRequireUserAction(SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        // One left over from an earlier try would only be in the way.
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val id = installer.createSession(params)
        // Android fills in the answer, so this one has to be changeable; it can only reach our own receiver.
        val answer = PendingIntent.getBroadcast(context, release.code.toInt(), Intent(context, Answer::class.java), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        installer.openSession(id).use { session ->
            session.openWrite("nira", 0, file.length()).use { out -> file.inputStream().use { it.copyTo(out, 256 * 1024) }; session.fsync(out) }
            session.commit(answer.intentSender)
        }
    }

    private fun ours(apk: File, code: Long): Boolean {
        val pm = context.packageManager
        val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
        val new = pm.getPackageArchiveInfo(apk.path, flags) ?: return false
        val now = pm.getPackageInfo(context.packageName, flags)
        fun signers(p: android.content.pm.PackageInfo) = p.signingInfo?.apkContentsSigners.orEmpty().map { it.toCharsString() }.toSet()
        return new.packageName == context.packageName && new.longVersionCode == code && signers(new).isNotEmpty() && signers(new) == signers(now)
    }

    private fun sha256(f: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input -> val b = ByteArray(256 * 1024); while (true) { val n = input.read(b); if (n < 0) break; digest.update(b, 0, n) } }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun <T> open(url: String, read: (HttpURLConnection) -> T): T {
        val u = URL(url)
        check(u.protocol == "https" || BuildConfig.DEBUG) { "updates come over https only" }
        val c = u.openConnection() as HttpURLConnection
        c.connectTimeout = 20_000
        c.readTimeout = 30_000
        try { check(c.responseCode == 200) { "$url answered ${c.responseCode}" }; return read(c) } finally { c.disconnect() }
    }

    /** What Android says about an install: usually "ask the person first". */
    class Answer : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                // Android doesn't let an app that isn't on screen open anything; a notification can.
                if (!context.nira.onScreen) UpdateJob.tell(context)
                else intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            } else if (status != PackageInstaller.STATUS_SUCCESS) {
                android.util.Log.w("Nira", "install: $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
            }
        }
    }
}
