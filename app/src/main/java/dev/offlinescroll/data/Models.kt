package dev.offlinescroll.data

data class Video(
    val key: String,
    val name: String,
    val folder: String,
    val durationMs: Long,
    val sizeBytes: Long = 0,
    val fileId: String = key,
    val modified: Long = 0L,
    val identity: String = key,
)

data class VideoFlag(val favorite: Boolean = false, val hidden: Boolean = false, val liked: Boolean = false)
data class Preferences(
    val gallery: Boolean = false,
    val muted: Boolean = true,
    val autoNext: Boolean = false,
    val lowResource: Boolean = false,
    val rememberSession: Boolean = true,
    val fill: Boolean = false,
    val speed: Float = 1f,
    val introSeen: Boolean = false,
    val appearance: Appearance = Appearance.AUTOMATIC,
)
data class Session(val queue: QueueSnapshot, val positionMs: Long)

enum class Appearance { AUTOMATIC, LIGHT, DARK }
enum class Access { FULL, PARTIAL, DENIED }
enum class DurationFilter { ALL, SHORT, MEDIUM, LONG }

data class LibraryFilter(
    val query: String = "",
    val folder: String? = null,
    val favorites: Boolean = false,
    val duration: DurationFilter = DurationFilter.ALL,
) {
    fun accepts(video: Video, flag: VideoFlag): Boolean =
        !flag.hidden && (!favorites || flag.favorite) &&
            (folder == null || video.folder == folder) &&
            video.name.contains(query, ignoreCase = true) && when (duration) {
                DurationFilter.ALL -> true
                DurationFilter.SHORT -> video.durationMs in 0 until 60_000
                DurationFilter.MEDIUM -> video.durationMs in 60_000 until 300_000
                DurationFilter.LONG -> video.durationMs >= 300_000
            }
}

/** URI shape gate shared by ingestion and playback; no generic provider or picker URI is trusted. */
object LocalUriPolicy {
    fun allows(scheme: String?, authority: String?, segments: List<String>): Boolean {
        if (scheme != "content") return false
        return when (authority) {
            "media" -> segments.size == 4 && segments[0] != "picker" &&
                segments[1] == "video" && segments[2] == "media" &&
                segments[3].toLongOrNull()?.let { it >= 0 } == true
            "com.android.providers.media.documents" -> segments.size == 2 &&
                segments[0] == "document" && segments[1].matches(Regex("video:[0-9]+"))
            "com.android.externalstorage.documents" -> segments.size == 2 &&
                segments[0] == "document" && segments[1].let { document ->
                    val root = document.substringBefore(':', "")
                    val path = document.substringAfter(':', "")
                    (root == "primary" || root.matches(Regex("[0-9a-fA-F]{4}-[0-9a-fA-F]{4}"))) &&
                        path.isNotEmpty() && !path.startsWith('/') &&
                        path.split('/').none { it == "." || it == ".." || it.isEmpty() } &&
                        '\u0000' !in path && '\\' !in path
                }
            else -> false
        }
    }
}

internal fun visiblePath(path: String) = path.split('/').none { it.startsWith('.') }
