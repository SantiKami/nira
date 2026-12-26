package app.nira.browser.download

import app.nira.browser.data.WhenOver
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

    /** The video that is open, and how much of it is left. Nothing for a loop, a live stream or while it is paused. */
    const val SONG = """(function(){var v=document.querySelector('video'),q=new URLSearchParams(location.search);
if(!v||location.pathname!='/watch'||!q.get('v')||v.loop||v.paused||v.ended||!isFinite(v.duration)||window[Symbol.for('nira:part')])return null;
return {id:q.get('v'),list:q.get('list'),left:Math.round((v.duration-v.currentTime)/(v.playbackRate||1)*1000)}})()"""

    /** The rows of the list beside the video, and whose turn it is. */
    private const val ROWS = """function own(l){return l&&!/^RD/.test(l)?l:null}
function row(a){try{return new URL(a.href).searchParams.get('v')}catch(e){}}
function rows(){return Array.from(document.querySelectorAll('ytm-playlist-panel-video-renderer')).map(function(r){return {on:r.getAttribute('aria-selected')=='true',a:r.querySelector('a[href*="/watch"]')}}).filter(function(r){return r.a})}"""

    /**
     * What follows: the next one of the list the page shows, otherwise what YouTube answers when asked as the page itself does.
     * The whole list over and over is fine; a mixed order the page does itself. The answer lands where [ANSWER] finds it.
     */
    fun askNext(id: String, list: String?, over: WhenOver) = """(function(id,list,over){var k=Symbol.for('nira:next');window[k]=null;$ROWS
var on=document.querySelectorAll('[class*=playlist-engagement-panel] button[aria-pressed=true]'),mode='NORMAL';
if(list&&on.length){if(on.length>1||!on[0].closest('.icon-loop_active'))return window[k]={};mode='LOOP'}
if(list){var l=rows(),at=l.findIndex(function(r){return r.on&&row(r.a)==id});if(at<0)at=l.findIndex(function(r){return row(r.a)==id});
var n=at<0?null:l[at+1]||(mode=='LOOP'||over=='AGAIN'?l[0]:null);if(n&&over!='SUGGESTED'&&(!own(list)||row(n.a)==id))n=null;if(n)return window[k]={id:row(n.a),list:list}}
if(over!='SUGGESTED')return window[k]={};
var b={context:ytcfg.get('INNERTUBE_CONTEXT'),videoId:id};if(list)b.playlistId=list;
fetch('/youtubei/v1/next?prettyPrint=false',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(b)}).then(function(r){return r.json()}).then(function(j){
var c=j.contents,s=((c.singleColumnWatchNextResults||c.twoColumnWatchNextResults).autoplay.autoplay.sets||[]).filter(function(x){return x.mode==mode})[0],w=s.autoplayVideo.watchEndpoint;
window[k]={id:w.videoId,list:w.playlistId}}).catch(function(){window[k]={}})})(${JSONObject.quote(id)},${list?.let(JSONObject::quote)},"$over")"""

    /**
     * Keeps the page from going on to what YouTube suggests: just before the end it goes back to the start, and stops there or plays again.
     * Stopping at the end itself isn't enough, YouTube takes that for the end and goes on.
     * A list's own order, repeat and shuffle stay the page's business; so does everything when its rows can't be found.
     */
    fun whenOver(over: WhenOver) = """(function(over){var k=Symbol.for('nira:over');if(k in window){window[k]=over;return}
Object.defineProperty(window,k,{value:over,writable:true});$ROWS
function mine(v){return window[k]!='SUGGESTED'&&!window[Symbol.for('nira:hold')]&&!window[Symbol.for('nira:part')]&&location.pathname=='/watch'&&v.tagName=='VIDEO'&&isFinite(v.duration)&&v.duration>0&&!v.loop&&!document.querySelector('.ad-showing')}
function left(v){return (v.duration-v.currentTime)/(v.playbackRate||1)}
function next(){var q=new URLSearchParams(location.search);if(!own(q.get('list')))return null;
if(!rows().length||document.querySelector('[class*=playlist-engagement-panel] button[aria-pressed=true]'))return 'page';
var l=rows(),at=l.findIndex(function(r){return r.on});if(at<0)at=l.findIndex(function(r){return row(r.a)==q.get('v')});
return at<0||l[at+1]?'page':window[k]=='AGAIN'&&l.length>1?l[0]:null}
function back(v){v.currentTime=0;if(window[k]=='AGAIN'){var p=v.play();if(p)p.catch(function(){})}else v.pause()}
document.addEventListener('timeupdate',function(e){var v=e.target;if(!mine(v)||v.paused||left(v)>.6||next())return;back(v)},true);
document.addEventListener('ended',function(e){var v=e.target;if(!mine(v))return;var n=next();if(n=='page')return;e.stopImmediatePropagation();if(n)n.a.click();else back(v)},true)})("$over")"""

    /** Asks YouTube for the songs inside a long video: its own list, and what the description says. The answer lands where [PARTS] finds it. */
    fun askParts(id: String) = """(function(id){var k=Symbol.for('nira:parts');window[k]=null;
function find(x,n,out){if(!x||typeof x!='object')return out;for(var i in x){if(i===n)out.push(x[i]);else find(x[i],n,out)}return out}
function text(t){return t?t.simpleText||(t.runs||[]).map(function(r){return r.text}).join(''):''}
fetch('/youtubei/v1/next?prettyPrint=false',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({context:ytcfg.get('INNERTUBE_CONTEXT'),videoId:id})}).then(function(r){return r.json()}).then(function(j){
var v=document.querySelector('video');window[k]={long:v&&isFinite(v.duration)&&!document.querySelector('.ad-showing')?v.duration:0,marks:find(j,'macroMarkersListItemRenderer',[]).map(function(m){return {at:((m.onTap||{}).watchEndpoint||{}).startTimeSeconds,title:text(m.title)}}).filter(function(m){return m.at>=0}),
text:find(j,'attributedDescriptionBodyText',[]).concat(find(j,'attributedDescription',[])).map(function(d){return d.content||''})[0]||''}}).catch(function(){window[k]={}})})(${JSONObject.quote(id)})"""
    const val PARTS = "window[Symbol.for('nira:parts')]"

    /** Which part of the video is played over and over, if any, and where the video is. */
    const val PART = """(function(){var v=document.querySelector('video'),p=window[Symbol.for('nira:part')];return {at:v?v.currentTime:0,loop:!!p}})()"""

    /** Plays the video from [from]. With [loop] it goes back there at [to], until the video is moved to somewhere else or another one is opened. */
    fun playPart(id: String, from: Int, to: Int?, loop: Boolean, move: Boolean) = """(function(id,from,to,loop,move){var k=Symbol.for('nira:part'),v=document.querySelector('video');if(!v)return;
if(!(k in window)){Object.defineProperty(window,k,{value:null,writable:true});
var busy=function(){return !window[k]||window[Symbol.for('nira:hold')]||document.querySelector('.ad-showing')};
document.addEventListener('timeupdate',function(e){var v=e.target,p=window[k],t=v.currentTime;if(busy()||v.seeking)return;
if(new URLSearchParams(location.search).get('v')!=p.id){window[k]=null;return}
// YouTube's player shows another time for a moment when it reloads: only a while elsewhere means that someone moved it.
if(t<p.from-1||t>p.to+2){p.out=p.out||Date.now();if(Date.now()-p.out>1500)window[k]=null;return}
p.out=0;
if(t>=Math.min(p.to-.2,v.duration-1))v.currentTime=p.from},true);
document.addEventListener('ended',function(e){if(busy())return;e.stopImmediatePropagation();e.target.currentTime=window[k].from;e.target.play()},true)}
window[k]=null;if(move)v.currentTime=from;if(loop)window[k]={id:id,from:from,to:to||1e9};
if(move){var p=v.play();if(p)p.catch(function(){})}})(${JSONObject.quote(id)},$from,$to,$loop,$move)"""

    /** Keeps the page's video silent, whatever the page does; with [still] it also stops as soon as it starts. */
    fun hush(on: Boolean, still: Boolean) = """(function(on,still){var k=Symbol.for('nira:hold'),p=document.querySelector('video');
if(!(k in window)){Object.defineProperty(window,k,{value:0,writable:true});['play','volumechange','playing'].forEach(function(n){document.addEventListener(n,function(e){if(!window[k])return;if(!e.target.muted)e.target.muted=true;if(n=='playing'&&window[k]>1)e.target.pause()},true)})}
window[k]=on?still?2:1:0;if(on&&p){p.muted=true;if(still)p.pause()}})($on,$still)"""

    /** To another video as if it had been tapped: the page then knows the way back to the one before. */
    fun go(id: String, list: String?) = """(function(id,list){if(new URLSearchParams(location.search).get('v')==id)return;$ROWS
var r=list&&rows().filter(function(r){return row(r.a)==id})[0],a=r&&r.a;if(!a){a=document.createElement('a');a.href='/watch?v='+id+(list?'&list='+list:'');a.style.display='none';document.body.appendChild(a);setTimeout(function(){a.remove()},0)}
a.click()})(${JSONObject.quote(id)},${list?.let(JSONObject::quote)})"""

    /** Where the page's video is. */
    const val PLACE = """(function(){var v=document.querySelector('video');if(!v)return null;
return {at:Math.round(v.currentTime*1000),paused:v.paused,flows:!v.paused&&!v.seeking&&v.readyState>2}})()"""
    const val ANSWER = "window[Symbol.for('nira:next')]"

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
