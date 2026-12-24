package app.nira.browser.web

import java.net.URI
import java.net.URLEncoder

object UrlTools {
    private val SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")
    private val HOST = Regex("^(localhost|[\\p{L}\\p{N}-]+(\\.[\\p{L}\\p{N}-]+)+)(:\\d{1,5})?([/?#].*)?$")

    /** Lower-case host without "www.", or "" when there is none. */
    fun isYouTube(url: String) = host(url).let { it == "youtu.be" || it == "youtube.com" || it.endsWith(".youtube.com") }

    fun host(url: String): String {
        val rest = url.substringAfter("://", "")
        if (rest.isEmpty()) return ""
        val authority = rest.takeWhile { it != '/' && it != '?' && it != '#' }.substringAfterLast('@')
        val host = if (authority.startsWith("[")) authority.substringBefore(']') + "]" else authority.substringBefore(':')
        return host.lowercase().removePrefix("www.")
    }

    fun isWeb(url: String) = url.startsWith("https://", true) || url.startsWith("http://", true)

    /** Turns what someone typed into an address: a link if it looks like one, a search otherwise. */
    fun fromInput(input: String, searchTemplate: String): String {
        val text = input.trim()
        return when {
            isWeb(text) && ' ' !in text -> text
            ' ' !in text && HOST.matches(text) && !(SCHEME.containsMatchIn(text) && ':' !in text.substringBefore('/').drop(1)) -> "https://$text"
            else -> searchTemplate.replace("%s", URLEncoder.encode(text, "UTF-8"))
        }
    }

    /** First web link inside shared text such as "Watch this! https://…". */
    fun firstLink(text: String): String? =
        Regex("https?://[^\\s<>\"']+").find(text)?.value?.trimEnd('.', ',', ')', ']', '!', ';')

    /** http → https, except for addresses on the local network, which rarely have certificates. */
    fun upgrade(url: String): String =
        if (url.startsWith("http://", true) && !isLocal(host(url))) "https://" + url.substring(7) else url

    fun isLocal(host: String): Boolean {
        if (host == "localhost" || host.endsWith(".local") || host.startsWith("[")) return true
        val p = host.split('.').mapNotNull { it.toIntOrNull() }
        if (p.size != 4 || host.count { it == '.' } != 3) return false
        return p[0] == 10 || p[0] == 127 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31)
    }

    fun path(url: String): String = runCatching { URI(url).path }.getOrNull()
        ?: url.substringAfter("://").substringAfter('/', "").substringBefore('?').substringBefore('#')
}

/** What a page is trying to do when it leaves the web. */
sealed interface Leave {
    /** Opens another installed app; only after the person agrees. */
    data class OpenApp(val uri: String) : Leave
    /** Leads to installing something: a store page. Never happens on its own. */
    data class InstallPage(val uri: String) : Leave
    /** Carry on in the browser instead. */
    data class Web(val url: String) : Leave
    data object Ignore : Leave
}

object LeaveRules {
    private val NEVER = setOf("javascript", "data", "file", "content", "blob", "about", "chrome", "android-app")

    /** @param tapped whether a real tap started this. Pages can't leave the browser by themselves. */
    fun decide(url: String, tapped: Boolean): Leave {
        val scheme = url.substringBefore(':').lowercase()
        val fallback = Regex("S\\.browser_fallback_url=([^;]+)").find(url)?.groupValues?.get(1)
            ?.let { java.net.URLDecoder.decode(it, "UTF-8") }?.takeIf { UrlTools.isWeb(it) }
        val store = scheme == "market" || isStore(url)
        return when {
            UrlTools.isWeb(url) -> if (isStore(url) && !tapped) Leave.Ignore else Leave.Web(url)
            scheme in NEVER -> Leave.Ignore
            !tapped -> Leave.Ignore
            store -> Leave.InstallPage(url)
            fallback != null && !isStore(fallback) -> Leave.Web(fallback)
            fallback != null -> Leave.InstallPage(url)
            else -> Leave.OpenApp(url)
        }
    }

    fun isStore(url: String): Boolean {
        val u = url.lowercase()
        return "scheme=market" in u || "package=com.android.vending" in u || UrlTools.host(u) in
            setOf("play.google.com", "market.android.com", "apkpure.com", "apps.apple.com", "appgallery.huawei.com")
    }

    fun isAppFile(url: String, mime: String?, name: String?): Boolean {
        val exts = listOf(".apk", ".apks", ".apkm", ".xapk", ".aab")
        val path = UrlTools.path(url).lowercase()
        return mime.equals("application/vnd.android.package-archive", true) ||
            exts.any { path.endsWith(it) || name.orEmpty().lowercase().endsWith(it) }
    }
}
