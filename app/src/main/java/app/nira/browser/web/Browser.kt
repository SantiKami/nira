package app.nira.browser.web

import android.app.ActivityManager
import app.nira.browser.play.PagePlayService
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.nira.browser.data.Settings
import org.json.JSONArray
import org.json.JSONObject

/** The open tabs, and which one is on screen. */
class Browser(private val host: Tab.Host, private val settings: Settings) {
    val tabs = mutableStateListOf<Tab>()
    var current by mutableStateOf(restore()); private set

    private fun restore(): Tab {
        val saved = runCatching { JSONObject(settings.openTabs) }.getOrNull()
        val list = saved?.optJSONArray("tabs") ?: JSONArray()
        for (i in 0 until list.length()) list.getJSONObject(i).let { tabs += Tab(host, it.getString("url"), it.getString("title")) }
        if (tabs.isEmpty()) tabs += Tab(host)
        return tabs[(saved?.optInt("current") ?: 0).coerceIn(tabs.indices)]
    }

    fun save() {
        settings.openTabs = JSONObject().put("current", tabs.indexOf(current))
            .put("tabs", JSONArray(tabs.map { JSONObject().put("url", it.url).put("title", it.title) })).toString()
    }

    fun select(tab: Tab) {
        if (tab !== current) current.leaveScreen()
        current = tab
        tab.comeBack()
        tab.wake()
        // Keep the nearest few pages alive; the rest come back where they were left.
        tabs.filter { it !== tab && it.web != null }.dropLast(live).filterNot { it.shelved }.forEach { it.sleep() }
        save()
    }

    fun add(url: String = "", show: Boolean = true, after: Tab? = null): Tab {
        // Reuse an empty tab rather than piling them up.
        val tab = if (after == null) tabs.firstOrNull { it.isHome } ?: Tab(host).also { tabs += it }
        else Tab(host).also { tabs.add(tabs.indexOf(after) + 1, it) }
        if (show) select(tab)
        if (url.isNotEmpty()) tab.open(url)
        return tab
    }

    fun close(tab: Tab) {
        val at = tabs.indexOf(tab)
        if (at < 0) return
        tabs.removeAt(at)
        tab.destroy()
        if (tabs.isEmpty()) tabs += Tab(host)
        if (tab === current) select(tabs[(at - 1).coerceIn(tabs.indices)]) else save()
    }

    fun closeAll() { tabs.toList().forEach { it.destroy() }; tabs.clear(); tabs += Tab(host); current = tabs[0]; save() }

    /** Memory is needed elsewhere: only the page someone will come back to, and one that is playing, stay loaded. */
    fun spare() = tabs.filter { it !== current && it.web != null && it !== PagePlayService.tab && !it.shelved }.forEach { it.sleep() }

    /** Pages kept loaded besides the one on screen. With little memory, the page being read needs it more. */
    private val live = ActivityManager.MemoryInfo().also { host.activity.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.let { if (it.totalMem < 5_000_000_000) 1 else 3 }
}
