package app.nira.browser.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** @param jobs ids of finished downloads, in playing order. */
data class Playlist(val id: Long, val name: String, val jobs: List<String>)

/** Lists of saved songs and videos, made by the person. Kept in the database, shown from here. */
class Playlists(private val db: Db) {
    private val lists = MutableStateFlow(db.playlists())
    val all: StateFlow<List<Playlist>> = lists

    fun create(name: String): Long = db.newPlaylist(name.trim()).also { refresh() }
    fun delete(id: Long) { db.deletePlaylist(id); refresh() }
    /** Twice the same song in a list is hardly ever meant. */
    fun add(id: Long, job: String) = change(id) { if (job in it) it else it + job }
    fun remove(id: Long, job: String) = change(id) { it - job }
    fun move(id: Long, job: String, by: Int) = change(id) { l ->
        val at = l.indexOf(job)
        if (at < 0) l else (l - job).toMutableList().apply { add((at + by).coerceIn(0, size), job) }
    }

    private fun change(id: Long, f: (List<String>) -> List<String>) {
        val list = lists.value.firstOrNull { it.id == id } ?: return
        db.fillPlaylist(id, f(list.jobs))
        refresh()
    }

    /** Also after a saved file was removed: it leaves its lists. */
    fun refresh() { lists.value = db.playlists() }
}
