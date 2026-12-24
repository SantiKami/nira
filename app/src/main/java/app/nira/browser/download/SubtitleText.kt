package app.nira.browser.download

import java.text.BreakIterator
import java.util.Locale

/** One line of subtitles; times in milliseconds. */
data class Cue(val from: Long, val to: Long, val text: String)

/**
 * Takes subtitles apart into sentences and puts the translation back on the screen in time.
 * A line of subtitles is often half a sentence, and half a sentence can't be translated well.
 */
object SubtitleText {
    private val TIME = Regex("(?:(\\d+):)?(\\d\\d):(\\d\\d)[,.](\\d{3})\\s*-->\\s*(?:(\\d+):)?(\\d\\d):(\\d\\d)[,.](\\d{3})")
    private val ENDS = Regex("[.?!…][\"'”’)\\]]*$")
    private val SHORT = Regex("(?i)^[\"'(]*(mr|mrs|ms|dr|st|vs|prof|jr|sr|no|etc|e\\.g|i\\.e|[a-z])\\.$")
    /** Sounds, as in [Music]; not something to translate as a sentence. */
    private val SOUND = Regex("^[\\[(][^\\])]*[\\])]$")
    private val SOUNDS = mapOf("music" to "ดนตรี", "applause" to "เสียงปรบมือ", "laughter" to "เสียงหัวเราะ", "cheering" to "เสียงเชียร์", "cheers and applause" to "เสียงเชียร์และปรบมือ")

    fun parse(text: String): List<Cue> = text.replace("\r", "").removePrefix("\uFEFF").split(Regex("\n[ \t]*\n")).mapNotNull { block ->
        val lines = block.lines()
        val at = lines.indexOfFirst { TIME.containsMatchIn(it) }
        if (at < 0) return@mapNotNull null
        val g = TIME.find(lines[at])!!.groupValues
        fun ms(i: Int) = ((g[i].ifEmpty { "0" }.toLong() * 60 + g[i + 1].toLong()) * 60 + g[i + 2].toLong()) * 1000 + g[i + 3].toLong()
        val words = lines.drop(at + 1).joinToString(" ").replace(Regex("<[^>]*>|\\{[^}]*\\}"), "").replace("&amp;", "&").replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
            .replace(Regex("[♪♫]|^\\s*(>>|-)\\s*"), " ").replace(Regex("\\s+"), " ").trim()
        Cue(ms(1), ms(5), words).takeIf { words.isNotEmpty() && it.to > it.from }
    }

    /** Whole sentences, each from its first word to its last. Without full stops, as in many machine-made subtitles: a line or two at a time. */
    fun sentences(cues: List<Cue>): List<Cue> {
        val stops = cues.sumOf { c -> c.text.split(' ').count { ENDS.containsMatchIn(it) } }
        val most = if (stops * 6 >= cues.size) 240 else 80
        val out = mutableListOf<Cue>()
        val now = StringBuilder()
        var from = 0L
        var to = 0L
        fun cut() { if (now.isNotEmpty()) out += Cue(from, maxOf(to, from + 1), now.toString()); now.clear() }
        cues.forEachIndexed { i, c ->
            val next = cues.getOrNull(i + 1)
            // Lines that roll up overlap; what counts is when the next one begins.
            val end = if (next != null && next.from in (c.from + 1) until c.to) next.from else c.to
            if (SOUND.matches(c.text)) { cut(); out += c.copy(to = end); return@forEachIndexed }
            val words = c.text.split(' ')
            var seen = 0
            words.forEachIndexed { n, w ->
                if (now.isEmpty()) from = c.from + (end - c.from) * seen / c.text.length else now.append(' ')
                now.append(w)
                seen += w.length + 1
                to = minOf(end, c.from + (end - c.from) * seen / c.text.length)
                val following = words.getOrNull(n + 1) ?: next?.text
                if (ENDS.containsMatchIn(w) && !SHORT.matches(w) && following?.firstOrNull()?.isLowerCase() != true) cut()
                else if (now.length > most * 3 / 2 || (now.length > most && w.endsWith(","))) cut()
            }
            if (next == null || next.from - end > 1500 || now.length > most * 2 / 3 && most < 200) cut()
        }
        cut()
        return out
    }

    /** @param translate many sentences at once, in the same order; an empty answer leaves the original */
    fun toThai(cues: List<Cue>, translate: (List<String>) -> List<String>): List<Cue> {
        val all = sentences(cues)
        val asked = all.filterNot { SOUND.matches(it.text) }
        val answers = asked.map { it.text }.distinct().let { texts -> texts.zip(translate(texts)).toMap() }
        return all.flatMap { c ->
            if (SOUND.matches(c.text)) {
                val sound = c.text.substring(1, c.text.length - 1).trim()
                return@flatMap listOf(c.copy(text = "[${SOUNDS[sound.lowercase()] ?: sound}]"))
            }
            spread(c.copy(text = tidy(answers[c.text].orEmpty()).ifEmpty { c.text }))
        }
    }

    /** The model writes some Thai letters in an unusual way that not every phone shows well. */
    fun tidy(s: String) = s.replace("จริ$1", "จริง").replace("$1", "")
        .replace(Regex("\u0E4D([\u0E48-\u0E4B]?)\u0E32"), "$1\u0E33").replace(Regex("([\u0E48-\u0E4B])\u0E4D\u0E32"), "$1\u0E33").replace("\u0E40\u0E40", "\u0E41")
        .replace(Regex("\\s+"), " ").trim()

    /** No more on the screen at once than two short lines, for as long as it takes to say. */
    private fun spread(c: Cue, most: Int = 72): List<Cue> {
        val parts = minOf((c.text.length + most - 1) / most, ((c.to - c.from) / 1000).toInt().coerceAtLeast(1))
        if (parts <= 1) return listOf(c)
        val words = BreakIterator.getWordInstance(Locale("th")).apply { setText(c.text) }
        val cuts = (1 until parts).map { n ->
            val ideal = c.text.length * n / parts
            // Thai puts a space where the voice pauses; else between two words, never inside one.
            c.text.indices.filter { c.text[it] == ' ' && kotlin.math.abs(it - ideal) < 14 }.minByOrNull { kotlin.math.abs(it - ideal) } ?: words.following(ideal - 1)
        }
        val edges = (listOf(0) + cuts + c.text.length).filter { it in 0..c.text.length }.distinct().sorted()
        return edges.zipWithNext { a, b ->
            fun at(i: Int) = c.from + (c.to - c.from) * i / c.text.length
            Cue(at(a), at(b), c.text.substring(a, b).trim())
        }.filter { it.text.isNotEmpty() }
    }

    fun write(cues: List<Cue>): String {
        fun time(ms: Long) = String.format(Locale.ROOT, "%02d:%02d:%02d,%03d", ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000)
        return cues.withIndex().joinToString("") { (i, c) -> "${i + 1}\n${time(c.from)} --> ${time(c.to)}\n${c.text}\n\n" }
    }
}
