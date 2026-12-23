package dev.offlinescroll.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.ContentResolver
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.ParcelFileDescriptor
import android.content.ClipData
import android.util.LruCache
import java.io.File
import java.io.IOException
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.system.Os
import android.system.OsConstants
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlin.random.Random
import java.io.FileNotFoundException

class LocalMedia(private val context: Context) {
    private val resolver get() = context.contentResolver

    fun access(): Access = when {
        Build.VERSION.SDK_INT >= 33 && granted(Manifest.permission.READ_MEDIA_VIDEO) -> Access.FULL
        Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> Access.PARTIAL
        Build.VERSION.SDK_INT <= 32 && granted(Manifest.permission.READ_EXTERNAL_STORAGE) -> Access.FULL
        else -> Access.DENIED
    }
    private fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun trusted(uri: Uri): Boolean {
        if (!LocalUriPolicy.allows(uri.scheme, uri.authority, uri.pathSegments)) return false
        @Suppress("DEPRECATION")
        val provider = context.packageManager.resolveContentProvider(uri.authority!!, 0) ?: return false
        return provider.applicationInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    }

    private data class Stamp(val uri: Uri, val inode: Long, val size: Long, val modified: Long, val changed: Long)
    private val durations = LruCache<Stamp, Long>(4096)

    private fun openVisible(uri: Uri, folders: MutableMap<String, Boolean>? = null): ParcelFileDescriptor {
        if (!trusted(uri)) throw SecurityException("Unverified source")
        val descriptor = resolver.openFileDescriptor(uri, "r") ?: throw FileNotFoundException()
        try {
            val fd = descriptor.fileDescriptor
            val stat = Os.fstat(fd)
            if (!OsConstants.S_ISREG(stat.st_mode) || stat.st_size <= 0) throw IOException("Empty or virtual file")
            val path = Os.readlink("/proc/self/fd/${descriptor.fd}")
            if (!visiblePath(path) || path.endsWith(" (deleted)")) throw FileNotFoundException()
            val parent = File(path).parentFile
            if (parent != null) {
                fun excluded() = generateSequence(parent) { it.parentFile }.any { File(it, ".nomedia").exists() }
                if (folders?.getOrPut(parent.path) { excluded() } ?: excluded()) throw FileNotFoundException()
            }
            if (Os.pread(fd, ByteArray(1), 0, 1, 0L) != 1) throw IOException("Unreadable file")
            return descriptor
        } catch (e: Throwable) {
            descriptor.close()
            throw e
        }
    }

    fun assertLocalReadable(uri: Uri) { openVisible(uri).close() }

    private fun inspect(uri: Uri, name: String, folder: String, hint: Long, folders: MutableMap<String, Boolean>? = null): Video {
        if (name.isBlank() || !visiblePath(name)) throw IOException("Hidden or unnamed video")
        return openVisible(uri, folders).use { descriptor ->
            val stat = Os.fstat(descriptor.fileDescriptor)
            val stamp = Stamp(uri, stat.st_ino, stat.st_size, stat.st_mtime, stat.st_ctime)
            val duration = durations.get(stamp) ?: run {
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(descriptor.fileDescriptor)
                    val track = (0 until extractor.trackCount).firstOrNull {
                        extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
                    } ?: throw IOException("No video track")
                    extractor.selectTrack(track)
                    if (extractor.sampleTime < 0) throw IOException("No video sample")
                    val format = extractor.getTrackFormat(track)
                    val ms = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1000 else 0L
                    (if (ms > 0) ms else hint.coerceAtLeast(1L)).also { durations.put(stamp, it) }
                } finally { extractor.release() }
            }
            Video(uri.toString(), name, folder, duration, stat.st_size, "${stat.st_dev}:${stat.st_ino}", stat.st_mtime)
        }
    }

    suspend fun chosen(uri: Uri): Video = withContext(Dispatchers.IO) {
        if (!trusted(uri) || resolver.getType(uri)?.startsWith("video/") != true) throw IOException("Not a local video")
        if (uri.authority == "com.android.externalstorage.documents" &&
            !visiblePath(uri.lastPathSegment.orEmpty().substringAfter(':'))) throw IOException("Hidden path")
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: throw FileNotFoundException()
        inspect(uri, name, DOCUMENT_FOLDER, 0).copy(identity = documentIdentity(uri))
    }

    fun catalogVersion(): String? = runCatching {
        if (Build.VERSION.SDK_INT >= 30) MediaStore.getExternalVolumeNames(context).sorted().joinToString("|") {
            "$it:${MediaStore.getVersion(context, it)}"
        }
        else if (Build.VERSION.SDK_INT >= 29) MediaStore.getVersion(context) else null
    }.getOrNull()

    fun galleryGeneration(): String? {
        if (Build.VERSION.SDK_INT < 30) return null
        return runCatching {
            MediaStore.getExternalVolumeNames(context).sorted().joinToString("|") {
                "$it:${MediaStore.getVersion(context, it)}:${MediaStore.getGeneration(context, it)}"
            }
        }.getOrNull()
    }

    private fun identity(uri: Uri, added: Long): String =
        if (added > 0L) "$uri#$added" else uri.toString()

    private fun documentIdentity(uri: Uri): String {
        val equivalent = runCatching {
            if (uri.authority == "media") uri
            else if (uri.authority == "com.android.providers.media.documents") {
                ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    uri.lastPathSegment.orEmpty().substringAfter(':').toLong())
            } else if (Build.VERSION.SDK_INT >= 29) MediaStore.getMediaUri(context, uri) else null
        }.getOrNull() ?: return uri.toString()
        val id = equivalent.lastPathSegment?.toLongOrNull() ?: return uri.toString()
        val added = runCatching {
            resolver.query(equivalent, arrayOf(MediaStore.MediaColumns.DATE_ADDED), null, null, null)
                ?.use { if (it.moveToFirst()) it.getLong(0) else 0L } ?: 0L
        }.getOrDefault(0L)
        val canonical = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
        return if (added > 0L || equivalent == uri) identity(canonical, added) else uri.toString()
    }

    private data class Candidate(
        val id: Long, val display: String, val folder: String, val duration: Long, val path: String,
        val size: Long, val modified: Long, val added: Long, val generation: Long
    ) {
        val stamp get() = listOf(size, modified, added, generation, duration, path.hashCode(), display, folder)
            .joinToString("\u0000")
    }

    /** A random keyset start, then bounded windows with a single wrap. No SQL RANDOM() sort. */
    @Suppress("DEPRECATION")
    internal suspend fun scanGallery(
        catalog: MediaCatalog, mark: String, recheck: Boolean, shouldThrottle: () -> Boolean,
        onBatch: suspend () -> Unit,
    ) = withContext(Dispatchers.IO) {
        check(access() != Access.DENIED)
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val id = MediaStore.Video.Media._ID
        val pathColumn = if (Build.VERSION.SDK_INT >= 29) MediaStore.MediaColumns.RELATIVE_PATH else MediaStore.MediaColumns.DATA
        val projection = buildList {
            addAll(listOf(id, OpenableColumns.DISPLAY_NAME, MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.BUCKET_DISPLAY_NAME, pathColumn, MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.DATE_ADDED))
            if (Build.VERSION.SDK_INT >= 30) add(MediaStore.MediaColumns.GENERATION_MODIFIED)
        }.toTypedArray()
        val conditions = buildList {
            if (Build.VERSION.SDK_INT >= 29) add("${MediaStore.MediaColumns.IS_PENDING} = 0")
            if (Build.VERSION.SDK_INT >= 30) add("${MediaStore.MediaColumns.IS_TRASHED} = 0")
        }
        val signal = CancellationSignal()
        val cancellation = launch(start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { signal.cancel() }
        }
        fun query(selection: String?, values: Array<String>?, limit: Int, descending: Boolean = false): List<Candidate> {
            val args = Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, (conditions + listOfNotNull(selection)).joinToString(" AND ").ifEmpty { null })
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, values)
                putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, if (descending) "$id DESC" else "$id ASC")
                putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
            }
            val cursor = resolver.query(collection, projection, args, signal) ?: throw IOException("MediaStore unavailable")
            return cursor.use {
                buildList {
                    while (size < limit && cursor.moveToNext()) add(Candidate(cursor.getLong(0), cursor.getString(1).orEmpty(),
                        cursor.getString(3).orEmpty(), cursor.getLong(2), cursor.getString(4).orEmpty(),
                        cursor.getLong(5), cursor.getLong(6), cursor.getLong(7),
                        if (projection.size > 8) cursor.getLong(8) else 0L))
                }
            }
        }
        try {
            val min = query(null, null, 1).firstOrNull()?.id ?: return@withContext
            val max = query(null, null, 1, descending = true).firstOrNull()?.id ?: return@withContext
            val pivot = if (min < max) Random.nextLong(min, max) else min
            var first = true
            // Bound path checks to a single batch. A later pass sees a changed .nomedia marker.
            for ((lower, upper) in listOf((pivot - 1) to max, (min - 1) to (pivot - 1))) {
                var after = lower
                while (after < upper) {
                    currentCoroutineContext().ensureActive()
                    if (access() == Access.DENIED) throw SecurityException("Media access revoked")
                    val rows = query("$id > ? AND $id <= ?", arrayOf(after.toString(), upper.toString()), if (first) 8 else 24)
                    if (rows.isEmpty()) break
                    val folders = mutableMapOf<String, Boolean>()
                    val batch = ArrayList<Pair<Video, String>>(rows.size)
                    for (row in rows.shuffled()) {
                        currentCoroutineContext().ensureActive()
                        if (!visiblePath(row.display) || !visiblePath(row.folder) || !visiblePath(row.path)) continue
                        val uri = ContentUris.withAppendedId(collection, row.id)
                        val cached = if (recheck) null else catalog.cached(uri.toString(), row.stamp)
                        val video = cached ?: try {
                            inspect(uri, row.display, row.folder, row.duration, folders).copy(identity = identity(uri, row.added))
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (e: SecurityException) {
                            if (access() == Access.DENIED) throw e
                            continue
                        } catch (_: Exception) { continue }
                        batch += video to row.stamp
                        if (first) {
                            catalog.record(batch, document = false, mark)
                            batch.clear()
                            first = false
                            onBatch()
                        }
                    }
                    if (batch.isNotEmpty()) {
                        catalog.record(batch, document = false, mark)
                        onBatch()
                    }
                    after = rows.last().id
                    delay(if (shouldThrottle()) 250 else 40)
                }
            }
        } finally { cancellation.cancel(); signal.cancel() }
    }

    suspend fun shareIntent(video: Video) = withContext(Dispatchers.IO) {
        val uri = Uri.parse(video.key)
        assertLocalReadable(uri)
        val mime = resolver.getType(uri)?.takeIf { it.startsWith("video/") } ?: "video/*"
        videoSendIntent(uri, video.name, mime)
    }

    fun persist(uri: Uri) {
        try { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        catch (_: SecurityException) { /* The source will be revalidated on every foreground refresh. */ }
    }

    fun release(uri: Uri) {
        try { resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        catch (_: SecurityException) { }
    }

    fun releaseAll() { resolver.persistedUriPermissions.forEach { release(it.uri) } }

}
internal fun videoSendIntent(uri: Uri, name: String, mime: String) = Intent(Intent.ACTION_SEND).apply {
    type = mime
    putExtra(Intent.EXTRA_STREAM, uri)
    clipData = ClipData.newRawUri(name, uri)
    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}

internal const val DOCUMENT_FOLDER = "\u0001documents"
