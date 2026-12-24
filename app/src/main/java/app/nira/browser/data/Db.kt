package app.nira.browser.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import app.nira.browser.download.Job
import app.nira.browser.download.JobState
import app.nira.browser.download.Kind

data class Page(val url: String, val title: String, val at: Long)

/** Everything stays on the phone. */
class Db(context: Context) : SQLiteOpenHelper(context, "nira.db", null, 3) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE history(url TEXT PRIMARY KEY, title TEXT NOT NULL, at INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX history_at ON history(at DESC)")
        db.execSQL("CREATE TABLE bookmarks(url TEXT PRIMARY KEY, title TEXT NOT NULL, at INTEGER NOT NULL)")
        db.execSQL(
            "CREATE TABLE downloads(id TEXT PRIMARY KEY, source TEXT NOT NULL, title TEXT NOT NULL, thumb TEXT, kind TEXT NOT NULL," +
                "height INTEGER NOT NULL, audio TEXT NOT NULL, referer TEXT, state TEXT NOT NULL, done INTEGER NOT NULL, total INTEGER NOT NULL," +
                "uri TEXT, mime TEXT, error TEXT, at INTEGER NOT NULL, subs TEXT)",
        )
        playlistTables(db)
    }

    private fun playlistTables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE playlists(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL)")
        db.execSQL("CREATE TABLE playlist_items(list INTEGER NOT NULL, job TEXT NOT NULL, place INTEGER NOT NULL, PRIMARY KEY(list, job))")
    }

    override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) {
        if (from < 2) db.execSQL("ALTER TABLE downloads ADD COLUMN subs TEXT")
        if (from < 3) playlistTables(db)
    }

    fun visit(url: String, title: String) = putPage("history", url, title)
    fun history(limit: Int = 500) = pages("SELECT url,title,at FROM history ORDER BY at DESC LIMIT $limit")
    fun clearHistory() { writableDatabase.delete("history", null, null) }
    fun removeHistory(url: String) { writableDatabase.delete("history", "url=?", arrayOf(url)) }

    fun bookmarks() = pages("SELECT url,title,at FROM bookmarks ORDER BY at DESC")
    fun isBookmarked(url: String) = readableDatabase.rawQuery("SELECT 1 FROM bookmarks WHERE url=?", arrayOf(url)).use { it.moveToFirst() }
    fun bookmark(url: String, title: String) = putPage("bookmarks", url, title)
    fun unbookmark(url: String) { writableDatabase.delete("bookmarks", "url=?", arrayOf(url)) }

    fun suggest(text: String): List<Page> {
        val like = "%" + text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        return pages(
            "SELECT url,title,MAX(at) FROM (SELECT * FROM bookmarks UNION ALL SELECT * FROM history) " +
                "WHERE url LIKE ? ESCAPE '\\' OR title LIKE ? ESCAPE '\\' GROUP BY url ORDER BY 3 DESC LIMIT 8", like, like,
        )
    }

    private fun putPage(table: String, url: String, title: String) {
        val v = ContentValues().apply { put("url", url); put("title", title.ifBlank { url }); put("at", System.currentTimeMillis()) }
        writableDatabase.insertWithOnConflict(table, null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun pages(sql: String, vararg args: String) = readableDatabase.rawQuery(sql, args).use { c ->
        buildList { while (c.moveToNext()) add(Page(c.getString(0), c.getString(1), c.getLong(2))) }
    }

    fun save(j: Job) {
        val v = ContentValues().apply {
            put("id", j.id); put("source", j.source); put("title", j.title); put("thumb", j.thumb); put("kind", j.kind.name)
            put("height", j.height); put("audio", j.audio); put("referer", j.referer); put("state", j.state.name)
            put("done", j.done); put("total", j.total); put("uri", j.uri); put("mime", j.mime); put("error", j.error); put("at", j.at); put("subs", j.subs)
        }
        writableDatabase.insertWithOnConflict("downloads", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteJob(id: String) {
        writableDatabase.delete("downloads", "id=?", arrayOf(id))
        writableDatabase.delete("playlist_items", "job=?", arrayOf(id))
    }

    fun playlists(): List<Playlist> {
        val items = readableDatabase.rawQuery("SELECT list,job FROM playlist_items ORDER BY list,place", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) }
        }.groupBy({ it.first }, { it.second })
        return readableDatabase.rawQuery("SELECT id,name FROM playlists ORDER BY id", null).use { c ->
            buildList { while (c.moveToNext()) add(Playlist(c.getLong(0), c.getString(1), items[c.getLong(0)].orEmpty())) }
        }
    }

    fun newPlaylist(name: String) = writableDatabase.insertOrThrow("playlists", null, ContentValues().apply { put("name", name) })
    fun deletePlaylist(id: Long) { fillPlaylist(id, emptyList()); writableDatabase.delete("playlists", "id=?", arrayOf("$id")) }

    fun fillPlaylist(id: Long, jobs: List<String>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("playlist_items", "list=?", arrayOf("$id"))
            jobs.forEachIndexed { i, job -> db.insertOrThrow("playlist_items", null, ContentValues().apply { put("list", id); put("job", job); put("place", i) }) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun jobs(): List<Job> = readableDatabase.rawQuery("SELECT * FROM downloads ORDER BY at DESC", null).use { c ->
        fun Cursor.s(name: String) = getString(getColumnIndexOrThrow(name))
        fun Cursor.l(name: String) = getLong(getColumnIndexOrThrow(name))
        buildList {
            while (c.moveToNext()) add(
                Job(
                    id = c.s("id"), source = c.s("source"), title = c.s("title"), thumb = c.s("thumb"), kind = Kind.valueOf(c.s("kind")),
                    height = c.l("height").toInt(), audio = c.s("audio"), referer = c.s("referer"), state = JobState.valueOf(c.s("state")),
                    done = c.l("done"), total = c.l("total"), uri = c.s("uri"), mime = c.s("mime"), error = c.s("error"), at = c.l("at"), subs = c.s("subs"),
                ),
            )
        }
    }
}
