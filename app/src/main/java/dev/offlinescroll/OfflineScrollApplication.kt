package dev.offlinescroll

import android.app.Application
import android.content.ComponentCallbacks2
import dev.offlinescroll.data.MediaCatalog
import dev.offlinescroll.data.CommentStore
import dev.offlinescroll.data.LocalMedia
import dev.offlinescroll.data.LocalStore
import dev.offlinescroll.data.Thumbnails
import kotlinx.coroutines.flow.MutableStateFlow

class OfflineScrollApplication : Application() {
    val media by lazy { LocalMedia(this) }
    internal val catalog by lazy { MediaCatalog(this) }
    internal val comments by lazy { CommentStore(this) }
    val store by lazy { LocalStore(this) }
    val thumbnails by lazy { Thumbnails(this, media) }
    val pressure = MutableStateFlow(false)

    private var hot = false
    private var lowMemory = false
    fun foreground() { lowMemory = false; pressure.value = hot }
    fun thermalChanged(value: Boolean) {
        hot = value
        pressure.value = lowMemory || hot
        if (hot) thumbnails.clear()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        thumbnails.clear()
        // UI_HIDDEN is a normal background transition, not a low-memory warning.
        if (level in ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW..ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) { lowMemory = true; pressure.value = true }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        thumbnails.clear()
        lowMemory = true
        pressure.value = true
    }
}
