package dev.offlinescroll.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

internal data class VideoComment(val id: Long, val text: String, val updatedAt: Long)

internal class CommentStore(context: Context) : SQLiteOpenHelper(context, "local_comments.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE comments (
            id INTEGER PRIMARY KEY AUTOINCREMENT, video TEXT NOT NULL, body TEXT NOT NULL, updated INTEGER NOT NULL
        )""")
        db.execSQL("CREATE INDEX by_video ON comments(video, id DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun read(video: String, limit: Int): List<VideoComment> = readableDatabase.query("comments",
        arrayOf("id", "body", "updated"), "video = ?", arrayOf(video), null, null, "id DESC", limit.toString())
        .use { cursor ->
            buildList { while (cursor.moveToNext()) add(VideoComment(cursor.getLong(0), cursor.getString(1), cursor.getLong(2))) }
        }

    fun count(video: String): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM comments WHERE video = ?", arrayOf(video))
        .use { it.moveToFirst(); it.getInt(0) }

    fun save(video: String, id: Long?, body: String) {
        require(video.isNotBlank() && body.isNotBlank() && body.length <= MAX_LENGTH)
        val values = ContentValues().apply {
            put("video", video)
            put("body", body)
            put("updated", System.currentTimeMillis())
        }
        if (id == null) writableDatabase.insertOrThrow("comments", null, values)
        else check(writableDatabase.update("comments", values, "video = ? AND id = ?", arrayOf(video, id.toString())) == 1)
    }

    fun remove(video: String, id: Long) {
        writableDatabase.delete("comments", "video = ? AND id = ?", arrayOf(video, id.toString()))
    }

    fun clear() { writableDatabase.delete("comments", null, null) }

    companion object { const val MAX_LENGTH = 2000 }
}
