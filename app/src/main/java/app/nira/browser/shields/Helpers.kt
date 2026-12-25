package app.nira.browser.shields

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * Makes fresh helper scripts for the ad rules on the phone, out of uBlock Origin's own release.
 * They are written as modules, so a page nobody sees loads them; it has no way to the network.
 */
internal object Helpers {
    const val LATEST = "https://github.com/gorhill/uBlock/releases/latest"
    fun release(version: String) = "https://github.com/gorhill/uBlock/releases/download/$version/uBlock0_$version.chromium.zip"

    private const val HOME = "https://helpers.invalid/"
    private const val PAGE = """<!doctype html><script type="module">
const get = async p => { const r = await fetch(p); if (!r.ok) throw new Error(p + ' is missing'); return r }
try {
  const { build } = await import('/helpers.mjs'), { builtinScriptlets } = await import('/js/resources/scriptlets.js'), redirects = (await import('/js/redirect-resources.js')).default
  window.made = await build(builtinScriptlets, redirects, async n => new Uint8Array(await (await get('/web_accessible_resources/' + n)).arrayBuffer()), await (await get('/others.json')).json())
} catch (e) { window.failed = String(e) }
</script>"""

    /** Slow; not on the main thread. Throws when the release isn't what it used to be. */
    fun make(context: Context, zip: InputStream, to: File) {
        val files = HashMap<String, ByteArray>()
        var total = 0
        ZipInputStream(zip).use { z ->
            generateSequence { z.nextEntry }.filter { !it.isDirectory }.forEach { e ->
                val name = e.name.substringAfter('/')
                if (name.startsWith("js/") || name.startsWith("web_accessible_resources/")) {
                    val bytes = z.readBytes()
                    total += bytes.size
                    check(total < 40_000_000) { "release is too big" }
                    files["/$name"] = bytes
                }
            }
        }
        files["/helpers.mjs"] = context.assets.open("shields/helpers.mjs").use { it.readBytes() }
        files["/others.json"] = context.assets.open("shields/resources.dat").use { it.readBytes() }
        files["/"] = PAGE.toByteArray()
        to.writeText(run(context, files))
    }

    private fun run(context: Context, files: Map<String, ByteArray>): String {
        val main = Handler(Looper.getMainLooper())
        val answer = CompletableFuture<String>()
        var web: WebView? = null
        main.post {
            try {
                val w = WebView(context.applicationContext).also { web = it }
                @Suppress("SetJavaScriptEnabled")
                w.settings.javaScriptEnabled = true
                w.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                        val path = request.url.path.orEmpty()
                        val body = files[path].takeIf { request.url.host == "helpers.invalid" }
                        val kind = when { path == "/" -> "text/html"; path.endsWith("js") -> "text/javascript"; else -> "application/octet-stream" }
                        return WebResourceResponse(kind, "utf-8", if (body == null) 404 else 200, if (body == null) "Not Found" else "OK", emptyMap(), ByteArrayInputStream(body ?: ByteArray(0)))
                    }
                }
                w.loadUrl(HOME)
                fun look() {
                    if (answer.isDone) return
                    w.evaluateJavascript("window.failed?'!'+window.failed:window.made||''") {
                        val text = runCatching { JSONTokener(it).nextValue() as String }.getOrDefault("")
                        if (text.startsWith("!")) answer.completeExceptionally(IllegalStateException(text.drop(1)))
                        else if (text.isNotEmpty()) answer.complete(text)
                        else main.postDelayed(::look, 300)
                    }
                }
                main.postDelayed(::look, 300)
            } catch (e: Throwable) { answer.completeExceptionally(e) }
        }
        try { return answer.get(60, TimeUnit.SECONDS) } finally { answer.cancel(false); main.post { web?.destroy() } }
    }
}
