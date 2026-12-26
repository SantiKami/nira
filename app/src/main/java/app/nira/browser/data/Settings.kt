package app.nira.browser.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

enum class Search(val label: String, val template: String) {
    BRAVE("Brave Search", "https://search.brave.com/search?q=%s"),
    DUCK("DuckDuckGo", "https://duckduckgo.com/?q=%s"),
    GOOGLE("Google", "https://www.google.com/search?q=%s"),
}

enum class ThemeChoice { SYSTEM, LIGHT, DARK }

/** What a playlist does at the end of a song or of the list. */
enum class Repeat { ALL, ONE, OFF }

/** What YouTube does when a video is over. A playlist is always played on to its end; one that YouTube mixes itself is only suggestions. */
enum class WhenOver { SUGGESTED, STOP, AGAIN }

/** Preferences that the screens can observe directly. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var shieldsOn by bool("shields", true)
    var httpsFirst by bool("httpsFirst", true)
    var useSiteLogin by bool("useSiteLogin", false)
    var wifiOnly by bool("wifiOnly", false)
    var clearOnExit by bool("clearOnExit", false)
    var playOn by bool("playOn", true)
    var autoUpdate by bool("autoUpdate", true)
    /** How many connections one download may use at the same time, 1 to [MOST_CONNECTIONS]. */
    var connections by number("connections", 8)
    var saveSubs by bool("saveSubs", true)
    var subLang by text("subLang", app.nira.browser.download.SubtitlePicker.FIRST)
    var welcomed by bool("welcomed", false)
    var installAsked by bool("installAsked", false)
    /** Changes many times per page, so it is written to disk only by [keep]. */
    var blockedTotal by mutableLongStateOf(prefs.getLong("blockedTotal", 0))
    fun keep() = prefs.edit().putLong("blockedTotal", blockedTotal).apply()
    var shieldsUpdatedAt by long("shieldsUpdatedAt")
    var toolCheckedAt by long("toolCheckedAt")
    var appCheckedAt by long("appCheckedAt")
    /** A newer version that was found and not installed yet: "code name", or empty. */
    var appFound by text("appFound", "")
    var openTabs by text("tabs", "")

    private var searchName by text("search", Search.BRAVE.name)
    var search: Search
        get() = Search.entries.firstOrNull { it.name == searchName } ?: Search.BRAVE
        set(v) { searchName = v.name }

    private var repeatName by text("repeat", Repeat.ALL.name)
    var repeat: Repeat
        get() = Repeat.entries.firstOrNull { it.name == repeatName } ?: Repeat.ALL
        set(v) { repeatName = v.name }

    /** A song picked inside a long video is played over and over. */
    var loopPart by bool("loopPart", false)

    private var overName by text("whenOver", WhenOver.SUGGESTED.name)
    var whenOver: WhenOver
        get() = WhenOver.entries.firstOrNull { it.name == overName } ?: WhenOver.SUGGESTED
        set(v) { overName = v.name }

    private var themeName by text("theme", ThemeChoice.SYSTEM.name)
    var theme: ThemeChoice
        get() = ThemeChoice.entries.firstOrNull { it.name == themeName } ?: ThemeChoice.SYSTEM
        set(v) { themeName = v.name }

    /** Asked for every single request a page makes, so kept ready as a set. */
    var shieldsOffHosts: Set<String> by Pref(prefs.getString("offHosts", null).orEmpty().split('\n').filterTo(HashSet()) { it.isNotEmpty() }) {
        prefs.edit().putString("offHosts", it.joinToString("\n")).apply()
    }

    private fun bool(key: String, default: Boolean) = Pref(prefs.getBoolean(key, default)) { prefs.edit().putBoolean(key, it).apply() }
    private fun long(key: String) = Pref(prefs.getLong(key, 0)) { prefs.edit().putLong(key, it).apply() }
    private fun number(key: String, default: Int) = Pref(prefs.getInt(key, default)) { prefs.edit().putInt(key, it).apply() }
    private fun text(key: String, default: String) = Pref(prefs.getString(key, null) ?: default) { prefs.edit().putString(key, it).apply() }

    private class Pref<T>(first: T, private val save: (T) -> Unit) : ReadWriteProperty<Any?, T> {
        private var state by mutableStateOf(first)
        override fun getValue(thisRef: Any?, property: KProperty<*>) = state
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) { state = value; save(value) }
    }

    companion object { const val MOST_CONNECTIONS = 16 }
}
