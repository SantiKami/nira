package app.nira.browser.web

/** Guesses for the ad-block engine: WebView doesn't say what a request is for. */
object RequestKind {
    fun guess(url: String, accept: String?, mainFrame: Boolean): List<String> {
        if (mainFrame) return listOf("document")
        val a = accept.orEmpty().lowercase()
        val ext = UrlTools.path(url).substringAfterLast('/').substringAfterLast('.', "").lowercase()
        return when {
            "text/html" in a -> listOf("subdocument")
            "text/css" in a || ext == "css" -> listOf("stylesheet")
            a.startsWith("image/") || ext in setOf("png", "jpg", "jpeg", "gif", "webp", "svg", "avif", "ico") -> listOf("image")
            ext in setOf("js", "mjs") -> listOf("script")
            ext in setOf("woff", "woff2", "ttf", "otf") -> listOf("font")
            ext in MediaFinder.EXTENSIONS || ext == "ts" || ext == "m4s" -> listOf("media")
            else -> listOf("xmlhttprequest", "script")
        }
    }
}

/** A video or audio address a page asked for. */
data class FoundMedia(val url: String, val page: String, val kind: String)

object MediaFinder {
    val EXTENSIONS = setOf("mp4", "webm", "m3u8", "mpd", "mov", "mkv", "mp3", "m4a", "ogg", "opus", "flv", "m4v", "3gp")

    /** Sites that never load a plain media file but that the downloader understands. */
    private val VIDEO_PAGES = listOf(
        Regex("^(m\\.|music\\.)?youtube\\.com/(watch\\?|shorts/|live/|playlist\\?)"), Regex("^youtu\\.be/[\\w-]{6,}"),
        Regex("^(vm\\.|vt\\.)tiktok\\.com/\\w+"), Regex("^(m\\.)?tiktok\\.com/@[^/]+/(video|photo)/\\d+"),
        Regex("^(m\\.|web\\.)?facebook\\.com/(watch|reel/|share/[vr]/|[^/]+/videos/|video)"), Regex("^fb\\.watch/"),
        Regex("^instagram\\.com/([^/]+/)?(p|reel|reels|tv)/[\\w-]+"),
        Regex("^(mobile\\.)?(x|twitter)\\.com/[^/]+/status/\\d+"), Regex("^threads\\.(net|com)/@[^/]+/post/"),
        Regex("^(player\\.)?vimeo\\.com/(video/)?\\d+"), Regex("^dailymotion\\.com/video/"), Regex("^dai\\.ly/"),
        Regex("^(m\\.)?bilibili\\.(com|tv)/.*video/"), Regex("^(m\\.)?twitch\\.tv/(videos/|[^/]+/clip/)"), Regex("^clips\\.twitch\\.tv/"),
        Regex("^(m\\.)?soundcloud\\.com/[^/]+/[^/]+"), Regex("^(old\\.)?reddit\\.com/r/[^/]+/comments/"), Regex("^bsky\\.app/profile/[^/]+/post/"),
        Regex("^archive\\.org/details/."), Regex("^commons\\.(m\\.)?wikimedia\\.org/wiki/File:.*\\.(webm|ogv|mp3|ogg|opus)", RegexOption.IGNORE_CASE),
    )

    fun isVideoPage(url: String): Boolean {
        if (!UrlTools.isWeb(url)) return false
        val bare = url.substringAfter("://").removePrefix("www.")
        return VIDEO_PAGES.any { it.containsMatchIn(bare) }
    }

    fun match(url: String, page: String): FoundMedia? {
        if (!UrlTools.isWeb(url)) return null
        val file = UrlTools.path(url).substringAfterLast('/').lowercase()
        val ext = file.substringAfterLast('.', "")
        if (ext !in EXTENSIONS) return null
        // Pieces of a stream, not the stream itself.
        if (Regex("(seg|frag|chunk|init)[-_]?\\d*\\.(mp4|m4a|webm)$").containsMatchIn(file)) return null
        return FoundMedia(url, page, ext)
    }
}
