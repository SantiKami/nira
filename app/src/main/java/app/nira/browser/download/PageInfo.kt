package app.nira.browser.download

import app.nira.browser.web.UrlTools
import org.json.JSONArray
import org.json.JSONObject

/**
 * An open YouTube page already knows its video's title, sizes and languages, as its own player needs them.
 * Reading that takes no time and asks YouTube nothing, so the choices are there at once. Saving still goes through [MediaTool].
 */
object PageInfo {
    fun videoId(url: String): String? = if (!UrlTools.isYouTube(url)) null else
        Regex("(?:[?&]v=|/shorts/|/live/|youtu\\.be/)([\\w-]{11})(?![\\w-])").find(url)?.groupValues?.get(1)

    /** The page keeps its last video around while the next one opens, so the id has to match. */
    fun script(id: String) = """(function(id){function ok(r){return r&&r.videoDetails&&r.videoDetails.videoId===id&&r.streamingData}
var r=null;document.querySelectorAll('#movie_player,.html5-video-player').forEach(function(p){try{var x=p.getPlayerResponse();if(!r&&ok(x))r=x}catch(e){}});
if(!r&&ok(window.ytInitialPlayerResponse))r=window.ytInitialPlayerResponse;if(!r)return null;
return {status:(r.playabilityStatus||{}).status,video:r.videoDetails,formats:(r.streamingData.adaptiveFormats||[]).map(function(f){
return {mimeType:f.mimeType,width:f.width,height:f.height,fps:f.fps,contentLength:f.contentLength,bitrate:f.bitrate,audioChannels:f.audioChannels,audioTrack:f.audioTrack,drm:!!f.drmFamilies}}),
captions:(r.captions||{}).playerCaptionsTracklistRenderer}})(${JSONObject.quote(id)})"""

    /** @return null when the page doesn't tell enough; then the site has to be asked. */
    fun read(answer: String?, url: String, first: String): MediaInfo? = runCatching {
        val o = toYtDlp(JSONObject(answer.orEmpty()))
        if (FormatPicker.complete(o)) FormatPicker.parse(o, url, null, first).singleOrNull()?.takeIf { it.videos.isNotEmpty() && !it.live } else null
    }.getOrNull()

    /** The same facts in yt-dlp's words, so that one set of rules picks from both. */
    private fun toYtDlp(o: JSONObject): JSONObject {
        check(o.str("status") == "OK")
        val video = o.getJSONObject("video")
        val formats = o.getJSONArray("formats").objects().filter { it.optJSONObject("audioTrack")?.optBoolean("audioIsDefault", true) != false }
        val captions = o.optJSONObject("captions")
        val (machine, made) = captions?.optJSONArray("captionTracks")?.objects().orEmpty().filter { it.str("languageCode") != null }.partition { it.str("kind") == "asr" }
        val heard = machine.firstOrNull()?.str("languageCode")
        val auto = if (heard == null) emptyList() else listOf("$heard-orig", heard) + captions?.optJSONArray("translationLanguages")?.objects().orEmpty().mapNotNull { it.str("languageCode") }
        fun list(languages: List<String>) = JSONObject().apply { languages.forEach { put(it, JSONArray().put(JSONObject())) } }
        return JSONObject().put("title", video.str("title")).put("uploader", video.str("author")).put("duration", video.optInt("lengthSeconds")).put("is_live", video.optBoolean("isLive"))
            .put("thumbnail", video.optJSONObject("thumbnail")?.optJSONArray("thumbnails")?.objects()?.maxByOrNull { it.optInt("width") }?.str("url"))
            .put("language", formats.firstNotNullOfOrNull { it.optJSONObject("audioTrack")?.str("id")?.substringBefore('.') } ?: heard)
            .put("subtitles", list(made.mapNotNull { it.str("languageCode") })).put("automatic_captions", list(auto))
            // yt-dlp lists worst to best.
            .put("formats", JSONArray(formats.sortedBy { it.optLong("bitrate") }.map(::format)))
    }

    private fun format(f: JSONObject): JSONObject {
        val mime = f.getString("mimeType")
        val codec = mime.substringAfter("codecs=\"", "").substringBefore('"')
        val sound = mime.startsWith("audio/")
        return JSONObject().put("ext", if (mime.startsWith("video/")) mime.substringAfter('/').substringBefore(';') else if ("mp4" in mime) "m4a" else "webm")
            .put("vcodec", if (sound) "none" else codec).put("acodec", if (sound) codec else "none")
            .put("width", f.optInt("width")).put("height", f.optInt("height")).put("fps", f.optInt("fps")).put("filesize", f.optLong("contentLength")).put("tbr", f.optLong("bitrate") / 1000.0)
            .put("audio_channels", f.optInt("audioChannels", 2)).put("has_drm", f.optBoolean("drm"))
    }
}
