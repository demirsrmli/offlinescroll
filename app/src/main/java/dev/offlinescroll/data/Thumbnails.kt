package dev.offlinescroll.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.util.LruCache
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation

/** One optional thumbnail request at a time, shared by library tiles and nearby feed pages. */
class Thumbnails(private val context: Context, private val media: LocalMedia) {
    private val cache = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val gate = Semaphore(1)
    fun clear() = cache.evictAll()

    suspend fun load(video: Video, enabled: Boolean): Bitmap? {
        if (!enabled || Build.VERSION.SDK_INT < 29) return null
        val cacheKey = "${video.key}:${video.modified}:${video.sizeBytes}"
        cache.get(cacheKey)?.let { return it }
        return withContext(Dispatchers.IO) {
            gate.withPermit {
                currentCoroutineContext().ensureActive()
                cache.get(cacheKey)?.let { return@withPermit it }
                val uri = Uri.parse(video.key)
                if (!media.trusted(uri)) return@withPermit null
                val signal = CancellationSignal()
                val cancellation = launch(start = CoroutineStart.UNDISPATCHED) {
                    try { awaitCancellation() } finally { signal.cancel() }
                }
                try {
                    val bitmap = context.contentResolver.loadThumbnail(uri, Size(240, 144), signal)
                    currentCoroutineContext().ensureActive()
                    if (bitmap.allocationByteCount <= 512 * 1024) cache.put(cacheKey, bitmap)
                    bitmap
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) { null }
                finally { signal.cancel(); cancellation.cancel() }
            }
        }
    }
}
