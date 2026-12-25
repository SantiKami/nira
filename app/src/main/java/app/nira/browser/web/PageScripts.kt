package app.nira.browser.web

import app.nira.browser.shields.Shields
import org.json.JSONArray
import org.json.JSONObject

/** Small scripts run inside pages. Pages get no object to call back into the app with. */
object PageScripts {
    /** Hides ad boxes. One rule per selector, so a single odd selector can't spoil the rest. */
    fun hide(selectors: List<String>): String? {
        if (selectors.isEmpty()) return null
        return """(function(l){try{var s=new CSSStyleSheet();l.forEach(function(x){try{s.insertRule(x+'{display:none!important}',s.cssRules.length)}catch(e){}});
document.adoptedStyleSheets=[].concat(Array.from(document.adoptedStyleSheets||[]),[s])}catch(e){}})(${JSONArray(selectors)})"""
    }

    /** Site-specific helpers from the filter lists, run once per page and only on the page they were made for. uBlock's look for `scriptletGlobals` and stop without it. */
    fun scriptlets(c: Shields.Cosmetics, host: String): String? {
        if (c.script.isBlank()) return null
        val key = JSONObject.quote("nira:" + host)
        return "(function(){if(location.hostname.replace(/^www\\./,'')!==${JSONObject.quote(host)})return;var k=Symbol.for($key);if(window[k])return;" +
            "Object.defineProperty(window,k,{value:1});const scriptletGlobals={};${c.script}\n})()"
    }

    /** New class names and ids since the last look, plus any video that is on the page. */
    const val LOOK = """(function(){var k=Symbol.for('nira:seen'),s=window[k];if(!s){s={c:new Set(),i:new Set()};Object.defineProperty(window,k,{value:s})}
var c=[],i=[],n=document.querySelectorAll('[class],[id]');for(var x=0;x<n.length&&c.length<4000;x++){var e=n[x];
if(e.id&&!s.i.has(e.id)){s.i.add(e.id);i.push(e.id)}var l=e.classList;for(var y=0;y<l.length;y++)if(!s.c.has(l[y])){s.c.add(l[y]);c.push(l[y])}}
var v=[];document.querySelectorAll('video,audio').forEach(function(m){var u=m.currentSrc||m.src;if(u&&m.duration>3||u&&isNaN(m.duration))v.push(u)});
return {c:c,i:i,v:v.slice(0,10)}})()"""

    /** Remembers what it paused, so that [PLAY_MEDIA] continues exactly that. */
    const val PAUSE_MEDIA = """(function(){var l=[];document.querySelectorAll('video,audio').forEach(function(m){try{if(!m.paused){l.push(m);m.pause()}}catch(e){}});
if(l.length)Object.defineProperty(window,Symbol.for('nira:paused'),{value:l,configurable:true})})()"""
    const val PLAY_MEDIA = """(function(){var l=window[Symbol.for('nira:paused')]||Array.from(document.querySelectorAll('video,audio')).filter(function(m){return m.currentTime>0}).slice(0,1);
l.forEach(function(m){try{var p=m.play();if(p)p.catch(function(){})}catch(e){}})})()"""

    /** 2 = something is audibly playing, 1 = can't tell because of embedded pages, 0 = silent. */
    const val IS_PLAYING = """(function(){var l=document.querySelectorAll('video,audio');for(var i=0;i<l.length;i++)if(!l[i].paused&&!l[i].ended&&!l[i].muted&&l[i].volume>0)return 2;
return document.querySelector('iframe')?1:0})()"""
}
