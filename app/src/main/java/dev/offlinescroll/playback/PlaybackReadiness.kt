package dev.offlinescroll.playback

/** A new source never starts audible playback before its own first frame is rendered. */
internal class PlaybackReadiness {
    var mediaId = ""
        private set
    var hasFrame = false
        private set
    var wantsPlay = true
    var paging = false
    var attached = false
    private var serial = 0L

    fun begin(): String {
        mediaId = "local-frame-${++serial}"
        hasFrame = false
        return mediaId
    }
    fun rendered(id: String): Boolean {
        if (id != mediaId || id.isEmpty()) return false
        hasFrame = true
        return true
    }
    fun invalidate() { hasFrame = false; attached = false }
    val canPlay get() = attached && hasFrame && wantsPlay && !paging
}

/** Bound decoded pixels without excluding a portrait version of the same video. */
internal object VideoBudget {
    fun maxEdge(lowResource: Boolean) = if (lowResource) 1920 else 3840
    fun accepts(width: Int, height: Int, lowResource: Boolean): Boolean {
        if (width <= 0 || height <= 0) return true // Recheck when the decoder reports dimensions.
        val pixelLimit = if (lowResource) 1920L * 1080 else 3840L * 2160
        return width <= maxEdge(lowResource) && height <= maxEdge(lowResource) &&
            width.toLong() * height <= pixelLimit
    }
}
