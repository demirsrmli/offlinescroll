package dev.offlinescroll.data

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** All callers use the repository's serial IO mutex. No media bytes are stored here. */
class LocalStore(context: Context) {
    private val preferences = context.getSharedPreferences("local_records", Context.MODE_PRIVATE)
    private val sessionFile = AtomicFile(File(context.noBackupFilesDir, "session.json"))
    private val indexFile = AtomicFile(File(context.noBackupFilesDir, "library-index.json"))

    fun preferences() = Preferences(
        gallery = preferences.getBoolean("gallery", false),
        muted = preferences.getBoolean("muted", true),
        autoNext = preferences.getBoolean("auto_next", false),
        lowResource = preferences.getBoolean("low_resource", false),
        rememberSession = preferences.getBoolean("remember", true),
        fill = preferences.getInt("schema_version", 1) >= 2 && preferences.getBoolean("fill", false),
        speed = preferences.getFloat("speed", 1f).coerceIn(0.25f, 2f),
        introSeen = preferences.getBoolean("intro_seen", false),
        appearance = Appearance.entries.firstOrNull { it.name == preferences.getString("appearance", null) }
            ?: Appearance.AUTOMATIC,
    )

    fun save(value: Preferences) {
        preferences.edit().putBoolean("gallery", value.gallery).putBoolean("muted", value.muted)
            .putBoolean("auto_next", value.autoNext).putBoolean("low_resource", value.lowResource)
            .putBoolean("remember", value.rememberSession).putBoolean("fill", value.fill)
            .putFloat("speed", value.speed).putBoolean("intro_seen", value.introSeen)
            .putString("appearance", value.appearance.name).putInt("schema_version", 2).commit()
        if (!value.rememberSession) sessionFile.delete()
    }

    fun sources(): Set<String> = preferences.getStringSet("sources", emptySet())!!.toSet()
    fun setSources(uris: Set<String>) { preferences.edit().putStringSet("sources", uris).commit() }

    fun flags(): Map<String, VideoFlag> {
        val favorites = preferences.getStringSet("favorites", emptySet())!!.toSet()
        val hidden = preferences.getStringSet("hidden", emptySet())!!.toSet()
        val liked = preferences.getStringSet("liked", emptySet())!!.toSet()
        return (favorites + hidden + liked).associateWith { VideoFlag(it in favorites, it in hidden, it in liked) }
    }

    fun setFlags(flags: Map<String, VideoFlag>) {
        preferences.edit().putStringSet("favorites", flags.filterValues { it.favorite }.keys)
            .putStringSet("hidden", flags.filterValues { it.hidden }.keys)
            .putStringSet("liked", flags.filterValues { it.liked }.keys).commit()
    }

    fun saveSession(value: Session) {
        val data = JSONObject().put("order", JSONArray(value.queue.entries)).put("index", value.queue.index)
            .put("position", value.positionMs.coerceAtLeast(0)).toString().toByteArray(Charsets.UTF_8)
        val stream = sessionFile.startWrite()
        try { stream.write(data); sessionFile.finishWrite(stream) }
        catch (e: Exception) { sessionFile.failWrite(stream); throw e }
    }

    fun session(): Session? = try {
        if (sessionFile.baseFile.length() > 16 * 1024 * 1024) null else {
            val json = sessionFile.openRead().use { JSONObject(it.readBytes().toString(Charsets.UTF_8)) }
            val order = json.getJSONArray("order")
            Session(QueueSnapshot(List(order.length()) { order.getString(it) }, json.getInt("index")),
                json.optLong("position").coerceAtLeast(0))
        }
    } catch (_: Exception) { null }

    fun discardLegacyIndex() = indexFile.delete()

    fun clear() { preferences.edit().clear().commit(); sessionFile.delete(); indexFile.delete() }
}
