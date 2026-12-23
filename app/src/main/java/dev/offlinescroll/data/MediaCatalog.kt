package dev.offlinescroll.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlin.random.Random

internal data class CatalogRow(val video: Video, val rank: Long)
internal data class LibraryPage(val videos: List<Video> = emptyList(), val hasNext: Boolean = false)

/** Metadata only. Comments and the user's existing records are independent of this rebuildable cache. */
internal class MediaCatalog(context: Context) : SQLiteOpenHelper(context, "local_media.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE clips (
            uri TEXT PRIMARY KEY, title TEXT NOT NULL, folded_title TEXT NOT NULL, folder TEXT NOT NULL, duration INTEGER NOT NULL,
            size INTEGER NOT NULL, file_id TEXT NOT NULL, modified INTEGER NOT NULL, identity TEXT NOT NULL,
            document INTEGER NOT NULL, fingerprint TEXT NOT NULL, mark TEXT NOT NULL, rank INTEGER NOT NULL
        )""")
        db.execSQL("CREATE INDEX shuffle_rank ON clips(rank, uri)")
        db.execSQL("CREATE INDEX library_title ON clips(title COLLATE NOCASE, uri)")
        db.execSQL("CREATE INDEX clip_scope ON clips(document, mark)")
        db.execSQL("CREATE INDEX clip_identity ON clips(identity, document)")
        db.execSQL("CREATE TABLE flags (uri TEXT PRIMARY KEY, favorite INTEGER NOT NULL, hidden INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE catalog_info (name TEXT PRIMARY KEY, value TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun info(name: String): String? = readableDatabase.rawQuery(
        "SELECT value FROM catalog_info WHERE name = ?", arrayOf(name)
    ).use { if (it.moveToFirst()) it.getString(0) else null }

    fun setInfo(name: String, value: String?) {
        val db = writableDatabase
        if (value == null) db.delete("catalog_info", "name = ?", arrayOf(name))
        else db.insertWithOnConflict("catalog_info", null, ContentValues().apply {
            put("name", name)
            put("value", value)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun cached(uri: String, fingerprint: String): Video? = readableDatabase.query(
        "clips", COLUMNS, "uri = ? AND fingerprint = ?", arrayOf(uri, fingerprint), null, null, null
    ).use { if (it.moveToFirst()) it.video() else null }

    fun record(batch: List<Pair<Video, String>>, document: Boolean, mark: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for ((video, fingerprint) in batch) {
                val existing = db.query("clips", arrayOf("rank", "document"), "uri = ?", arrayOf(video.key), null, null, null)
                    .use { if (it.moveToFirst()) it.getLong(0) to (it.getInt(1) == 1) else null }
                if (!document && existing?.second == true) continue
                val values = ContentValues().apply {
                    put("uri", video.key)
                    put("title", video.name)
                    put("folded_title", foldSearch(video.name))
                    put("folder", video.folder)
                    put("duration", video.durationMs)
                    put("size", video.sizeBytes)
                    put("file_id", video.fileId)
                    put("modified", video.modified)
                    put("identity", video.identity)
                    put("document", if (document) 1 else 0)
                    put("fingerprint", fingerprint)
                    put("mark", mark)
                    put("rank", existing?.first ?: Random.nextLong())
                }
                db.insertWithOnConflict("clips", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun forgetMissing(document: Boolean, mark: String) {
        writableDatabase.delete("clips", "document = ? AND mark <> ?", arrayOf(if (document) "1" else "0", mark))
    }

    fun clearScope(document: Boolean) {
        writableDatabase.delete("clips", "document = ?", arrayOf(if (document) "1" else "0"))
        if (!document) setInfo("signature", null)
    }

    fun setFlags(flags: Map<String, VideoFlag>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("flags", null, null)
            for ((uri, flag) in flags) if (flag.favorite || flag.hidden) {
                db.insertOrThrow("flags", null, ContentValues().apply {
                    put("uri", uri)
                    put("favorite", if (flag.favorite) 1 else 0)
                    put("hidden", if (flag.hidden) 1 else 0)
                })
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun clear() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (table in listOf("clips", "catalog_info", "flags")) db.delete(table, null, null)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    // A null mark hides gallery rows until permission and catalog validity have been checked.
    private fun where(filter: LibraryFilter, hidden: Boolean, mark: String?, documents: Boolean): Query {
        val conditions = mutableListOf<String>()
        val args = mutableListOf<String>()
        val sources = mutableListOf<String>()
        if (documents) sources += "v.document = 1"
        if (mark != null) {
            sources += "(v.document = 0 AND v.mark = ?)"
            args += mark
        }
        conditions += if (sources.isEmpty()) "0" else sources.joinToString(" OR ", "(", ")")
        conditions += """NOT EXISTS (SELECT 1 FROM clips other WHERE other.identity = v.identity
            AND other.document <> v.document AND other.document = 0 AND other.mark = ?)"""
        args += mark.orEmpty()
        val flag = if (hidden) "hidden" else "favorite"
        val hasHidden = "EXISTS (SELECT 1 FROM flags WHERE uri = v.uri AND hidden = 1)"
        conditions += if (hidden) hasHidden else "NOT $hasHidden"
        if (!hidden && filter.favorites) conditions += "EXISTS (SELECT 1 FROM flags WHERE uri = v.uri AND $flag = 1)"
        if (!hidden) {
            filter.folder?.let { conditions += "v.folder = ?"; args += it }
            if (filter.query.isNotBlank()) {
                conditions += "v.folded_title LIKE ? ESCAPE '\\' COLLATE NOCASE"
                val escaped = foldSearch(filter.query).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
                args += "%$escaped%"
            }
            when (filter.duration) {
                DurationFilter.ALL -> Unit
                DurationFilter.SHORT -> conditions += "v.duration < 60000"
                DurationFilter.MEDIUM -> conditions += "v.duration >= 60000 AND v.duration < 300000"
                DurationFilter.LONG -> conditions += "v.duration >= 300000"
            }
        }
        return Query(conditions.joinToString(" AND "), args)
    }

    fun library(filter: LibraryFilter, hidden: Boolean, mark: String?, documents: Boolean, page: Int): LibraryPage {
        val where = where(filter, hidden, mark, documents)
        val result = rows(where, "v.title COLLATE NOCASE, v.uri", PAGE_SIZE + 1, page.coerceAtLeast(0).toLong() * PAGE_SIZE)
        return LibraryPage(result.take(PAGE_SIZE).map(CatalogRow::video), result.size > PAGE_SIZE)
    }

    fun folders(mark: String?, documents: Boolean): List<String> {
        val where = where(LibraryFilter(), false, mark, documents)
        return readableDatabase.rawQuery("SELECT DISTINCT v.folder FROM clips v WHERE ${where.sql} ORDER BY v.folder COLLATE NOCASE",
            where.args.toTypedArray()).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) } }
    }

    fun find(uri: String, mark: String?, documents: Boolean, filter: LibraryFilter): CatalogRow? {
        val where = where(filter, false, mark, documents)
        return rows(Query("${where.sql} AND v.uri = ?", where.args + uri), "v.rank", 1).firstOrNull()
    }

    fun next(filter: LibraryFilter, mark: String?, documents: Boolean, rank: Long, excluded: Set<String>, limit: Int): List<CatalogRow> {
        val base = where(filter, false, mark, documents)
        val exclude = if (excluded.isEmpty()) "" else " AND v.uri NOT IN (${excluded.joinToString { "?" }})"
        val from = Query("${base.sql}$exclude AND v.rank > ?", base.args + excluded + rank.toString())
        val first = rows(from, "v.rank, v.uri", limit)
        if (first.size == limit) return first
        val wrap = Query("${base.sql}$exclude AND v.rank <= ?", base.args + excluded + rank.toString())
        return first + rows(wrap, "v.rank, v.uri", limit - first.size)
    }

    private data class Query(val sql: String, val args: List<String>)

    private fun rows(where: Query, order: String, limit: Int, offset: Long = 0): List<CatalogRow> {
        val columns = COLUMNS.joinToString { "v.$it" }
        return readableDatabase.rawQuery("SELECT $columns, v.rank FROM clips v WHERE ${where.sql} ORDER BY $order LIMIT ? OFFSET ?",
            (where.args + limit.toString() + offset.toString()).toTypedArray()).use { cursor ->
            buildList { while (cursor.moveToNext()) add(CatalogRow(cursor.video(), cursor.getLong(COLUMNS.size))) }
        }
    }

    private fun Cursor.video() = Video(getString(0), getString(1), getString(2), getLong(3), getLong(4), getString(5), getLong(6), getString(7))

    companion object {
        const val PAGE_SIZE = 60
        private val COLUMNS = arrayOf("uri", "title", "folder", "duration", "size", "file_id", "modified", "identity")
    }
}


private fun foldSearch(text: String): String =
    java.text.Normalizer.normalize(text.lowercase(java.util.Locale.ROOT).replace('ı', 'i'), java.text.Normalizer.Form.NFD)
        .filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }
