package app.nira.browser.download

import org.json.JSONObject

/** One song of a long video, in seconds. The last one has no end of its own. */
data class Part(val title: String, val from: Int, val to: Int?)

/** Finds the songs in what [PageInfo.askParts] brought back. */
object Parts {
    private val STAMP = Regex("(?<![\\d:])(?:(\\d{1,2}):)?(\\d{1,3}):([0-5]\\d)(?![\\d:])")
    private val EDGE = charArrayOf(' ', '\t', '-', '–', '—', '|', '~', '→', '>', '[', ']', '(', ')', '•', ':', '.', ',', '\u200b')

    fun read(answer: JSONObject): List<Part> {
        val marks = answer.optJSONArray("marks")?.let { l -> (0 until l.length()).map { l.getJSONObject(it) }.map { it.getInt("at") to it.optString("title").trim() } }.orEmpty()
        // Some descriptions were written for another, longer video.
        val long = answer.optDouble("long", 0.0).takeIf { it > 0 } ?: Double.MAX_VALUE
        fun fits(l: List<Pair<Int, String>>) = inOrder(l.filter { it.first < long })
        return fits(marks.distinctBy { it.first }.sortedBy { it.first }).ifEmpty { fits(fromText(answer.optString("text"))) }
    }

    private fun fromText(text: String) = text.lines().mapNotNull { line ->
        val m = STAMP.find(line) ?: return@mapNotNull null
        val (h, min, s) = m.destructured
        (h.ifEmpty { "0" }.toInt() * 3600 + min.toInt() * 60 + s.toInt()) to line.replace(STAMP, " ").trim(*EDGE).replace(Regex("\\s+"), " ")
    }

    /** Times that jump back are something else, such as when a concert begins. */
    private fun inOrder(all: List<Pair<Int, String>>): List<Part> {
        val l = ArrayList<Pair<Int, String>>()
        all.forEach { if (l.isEmpty() || it.first > l.last().first) l += it }
        return if (l.size < 2) emptyList() else l.mapIndexed { i, (at, title) -> Part(title, at, l.getOrNull(i + 1)?.first) }
    }
}
