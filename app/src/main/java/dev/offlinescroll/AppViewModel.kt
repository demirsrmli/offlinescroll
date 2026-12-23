package dev.offlinescroll

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.offlinescroll.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.util.UUID
import kotlin.random.Random

data class AppState(
    val loaded: Boolean = false,
    val videos: List<Video> = emptyList(),
    val videoIndex: Map<String, Video> = videos.associateBy { it.key },
    val flags: Map<String, VideoFlag> = emptyMap(),
    val preferences: Preferences = Preferences(),
    val sources: Set<String> = emptySet(),
    val access: Access = Access.DENIED,
    val filter: LibraryFilter = LibraryFilter(),
    val queue: QueueSnapshot = QueueSnapshot(emptyList(), 0),
    val catalogRevision: Int = 0,
    val message: Int? = null,
    val resumeAvailable: Boolean = false,
    val restorePosition: Long = 0L,
    val pressure: Boolean = false,
    val playbackToken: Int = 0,
) {
    val current: Video? get() = queue.entries.getOrNull(queue.index)?.let(videoIndex::get)
}

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as OfflineScrollApplication
    private val mutable = MutableStateFlow(AppState())
    val state = mutable.asStateFlow()
    private val queue = FeedWindow()
    private val io = Mutex()
    private var scanJob: Job? = null
    private var ingestionJob: Job? = null
    private var feedJob: Job? = null
    private var foreground = false
    private var resetting = false
    private var documentsReady = false
    private var documentsComplete = false
    private var galleryMark: String? = null
    private var observedAccess = Access.DENIED
    private var refreshQueued = false
    private var forceQueued = false
    private var rank = Random.nextLong()
    private var feedRevision = 0
    private var saved: Session? = null
    private var position = 0L
    private val rejected = mutableSetOf<String>()
    @Volatile private var storageEpoch = 0
    @Volatile private var checkpointRevision = 0L

    init {
        viewModelScope.launch {
            val initial = withContext(Dispatchers.IO) {
                io.withLock {
                    app.store.discardLegacyIndex()
                    saved = app.store.session()
                    val flags = app.store.flags()
                    runCatching { app.catalog.setFlags(flags) }
                    Triple(app.store.preferences(), flags, app.store.sources())
                }
            }
            observedAccess = app.media.access()
            mutable.value = mutable.value.copy(loaded = true, preferences = initial.first, flags = initial.second,
                sources = initial.third, access = observedAccess)
            refresh()
        }
        viewModelScope.launch { app.pressure.collect { mutable.value = mutable.value.copy(pressure = it) } }
    }

    fun setForeground(active: Boolean) {
        foreground = active
        if (!active) {
            scanJob?.cancel()
            scanJob = null
            return
        }
        val access = app.media.access()
        val changed = access != observedAccess
        observedAccess = access
        mutable.value = mutable.value.copy(access = access)
        if ((changed && access != Access.FULL) || access == Access.PARTIAL) {
            galleryMark = null
            restrictFeedToDocuments()
        }
        refresh()
    }

    fun completeIntro() = preferences(mutable.value.preferences.copy(introSeen = true))

    fun permissionResult() {
        val access = app.media.access()
        observedAccess = access
        mutable.value = mutable.value.copy(access = access)
        // Partial access can change while the permission level itself stays unchanged.
        if (access != Access.FULL) {
            galleryMark = null
            restrictFeedToDocuments()
        }
        preferences(mutable.value.preferences.copy(gallery = true, introSeen = true))
        refresh()
    }

    fun setGallery(value: Boolean) {
        preferences(mutable.value.preferences.copy(gallery = value))
        if (!value) {
            galleryMark = null
            restrictFeedToDocuments()
        }
        scanJob?.cancel()
        scanJob = null
        refresh()
    }

    private fun restrictFeedToDocuments() {
        val current = mutable.value
        val allowed = current.videoIndex.filterKeys { it in current.sources }
        invalidateFeedRequest()
        publishFeed(queue.retain(allowed.keys), allowed)
        catalogChanged()
        app.thumbnails.clear()
    }

    fun retryLibrary() {
        rejected.clear()
        refresh(force = true)
    }

    fun refresh(force: Boolean = false) {
        if (!foreground || resetting || !mutable.value.loaded || ingestionJob?.isActive == true) return
        if (scanJob?.isActive == true) {
            refreshQueued = true
            forceQueued = forceQueued || force
            return
        }
        val start = mutable.value
        scanJob = viewModelScope.launch {
            try {
                if (start.sources.isNotEmpty() && (!documentsComplete || force)) syncDocuments(start.sources)
                else if (start.sources.isEmpty()) withContext(Dispatchers.IO) { app.catalog.clearScope(document = true) }
                if (start.preferences.gallery && app.media.access() != Access.DENIED) syncGallery(force)
                else {
                    galleryMark = null
                    withContext(Dispatchers.IO) { app.catalog.clearScope(document = false) }
                }
                pruneFeed()
                catalogChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (app.media.access() == Access.DENIED && galleryMark != null) {
                    mutable.value = mutable.value.copy(access = Access.DENIED)
                    galleryMark = null
                    restrictFeedToDocuments()
                    withContext(Dispatchers.IO) { app.catalog.clearScope(document = false) }
                } else if (force) mutable.value = mutable.value.copy(message = R.string.source_unavailable)
            } finally {
                if (currentCoroutineContext().isActive) {
                    scanJob = null
                    if (refreshQueued) {
                        val recheck = forceQueued
                        refreshQueued = false
                        forceQueued = false
                        refresh(recheck)
                    } else requestMore()
                }
            }
        }
    }

    private suspend fun syncDocuments(uris: Set<String>) {
        documentsComplete = false
        val mark = UUID.randomUUID().toString()
        withContext(Dispatchers.IO) { app.catalog.clearScope(document = true) }
        documentsReady = true
        for (source in uris) {
            currentCoroutineContext().ensureActive()
            val video = try { app.media.chosen(Uri.parse(source)) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { continue }
            withContext(Dispatchers.IO) { app.catalog.record(listOf(video to ""), document = true, mark) }
            catalogChanged()
        }
        documentsComplete = true
    }

    private suspend fun syncGallery(force: Boolean) {
        val access = app.media.access()
        val signature = if (access == Access.FULL) withContext(Dispatchers.IO) { app.media.galleryGeneration() } else null
        val version = withContext(Dispatchers.IO) { app.media.catalogVersion() }
        val catalog = app.catalog
        val oldMark = withContext(Dispatchers.IO) {
            if (version != catalog.info("version")) {
                catalog.clearScope(document = false)
                catalog.setInfo("version", version)
            }
            if (!force && signature != null && signature == catalog.info("signature")) catalog.info("mark")
            else {
                catalog.setInfo("signature", null)
                null
            }
        }
        if (oldMark != null) {
            galleryMark = oldMark
            catalogChanged()
            return
        }
        val mark = UUID.randomUUID().toString()
        // Keep already-authorized full-access pages on-screen until verified replacements arrive.
        if (access != Access.FULL) galleryMark = null
        app.media.scanGallery(catalog, mark, force, { mutable.value.pressure || mutable.value.preferences.lowResource }) {
            withContext(Dispatchers.Main.immediate) {
                galleryMark = mark
                catalogChanged()
            }
        }
        withContext(Dispatchers.IO) {
            catalog.forgetMissing(document = false, mark)
            catalog.setInfo("mark", mark)
            catalog.setInfo("signature", signature?.takeIf { it == app.media.galleryGeneration() })
        }
        galleryMark = mark
    }

    private fun effectiveMark(): String? {
        val state = mutable.value
        return galleryMark.takeIf { state.preferences.gallery && state.access != Access.DENIED }
    }

    internal suspend fun libraryPage(hidden: Boolean, page: Int): LibraryPage {
        val filter = mutable.value.filter
        val mark = effectiveMark()
        val docs = documentsReady
        return withContext(Dispatchers.IO) { app.catalog.library(filter, hidden, mark, docs, page) }
    }

    internal suspend fun folders(): List<String> {
        val mark = effectiveMark()
        val docs = documentsReady
        return withContext(Dispatchers.IO) { app.catalog.folders(mark, docs) }
    }

    private fun catalogChanged() {
        mutable.value = mutable.value.copy(catalogRevision = mutable.value.catalogRevision + 1)
        requestMore()
    }

    private fun invalidateFeedRequest() {
        feedRevision++
        feedJob?.cancel()
        feedJob = null
    }

    private fun requestMore() {
        val current = mutable.value
        if (resetting || feedJob?.isActive == true || current.queue.entries.size - current.queue.index >= 8) return
        val revision = feedRevision
        val mark = effectiveMark()
        val doc = documentsReady
        val positionAtStart = rank
        val snapshot = current.queue
        val scanning = scanJob?.isActive == true
        val excluded = rejected + snapshot.entries.toSet()
        feedJob = viewModelScope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    val candidates = app.catalog.next(current.filter, mark, doc, positionAtStart, excluded, 12)
                    if (candidates.isNotEmpty() || snapshot.entries.size < 2 || scanning) candidates
                    else app.catalog.next(current.filter, mark, doc, positionAtStart,
                        rejected + snapshot.entries.takeLast(1), 12)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
            if (revision == feedRevision) {
                if (result.isNotEmpty()) {
                    rank = result.last().rank
                    publishFeed(queue.append(result.map { it.video.key }), mutable.value.videoIndex + result.associate { it.video.key to it.video })
                }
                updateResume()
                feedJob = null
                if (current.catalogRevision != mutable.value.catalogRevision) requestMore()
            }
        }
    }

    private suspend fun updateResume() {
        val session = saved ?: return
        val key = session.queue.entries.getOrNull(session.queue.index) ?: return
        val mark = effectiveMark()
        val docs = documentsReady
        val filter = mutable.value.filter
        val available = withContext(Dispatchers.IO) { runCatching { app.catalog.find(key, mark, docs, filter) != null }.getOrDefault(false) }
        if (saved === session) mutable.value = mutable.value.copy(resumeAvailable = available)
    }

    private suspend fun pruneFeed() {
        val mark = effectiveMark()
        val doc = documentsReady
        val current = mutable.value
        val revision = feedRevision
        val live = withContext(Dispatchers.IO) {
            current.videoIndex.keys.mapNotNull { app.catalog.find(it, mark, doc, current.filter)?.video }.associateBy { it.key }
        }
        if (revision == feedRevision && current.videoIndex.keys == mutable.value.videoIndex.keys) {
            publishFeed(queue.retain(live.keys), live)
        }
    }

    private fun publishFeed(snapshot: QueueSnapshot, byKey: Map<String, Video>) {
        val visible = snapshot.entries.distinct().mapNotNull(byKey::get)
        val current = mutable.value
        if (current.current?.key != snapshot.entries.getOrNull(snapshot.index)) position = 0L
        mutable.value = current.copy(queue = snapshot, videos = visible, videoIndex = visible.associateBy { it.key }, restorePosition = position)
    }

    fun rejectPlayback(key: String) {
        if (mutable.value.current?.key != key) return
        rejected.add(key)
        publishFeed(queue.retain(mutable.value.videoIndex.keys - key), mutable.value.videoIndex)
        mutable.value = mutable.value.copy(message = R.string.skipped_unplayable)
        requestMore()
    }

    fun selectSources(uris: List<Uri>) {
        scanJob?.cancel()
        scanJob = null
        ingestionJob?.cancel()
        ingestionJob = viewModelScope.launch {
            val previous = mutable.value.sources
            val accepted = linkedSetOf<String>()
            var failed = false
            for (uri in uris.distinct()) {
                ensureActive()
                try {
                    app.media.chosen(uri)
                    app.media.persist(uri)
                    accepted.add(uri.toString())
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { failed = true }
            }
            if (accepted.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    io.withLock {
                        app.store.setSources(accepted)
                        (previous - accepted).forEach { app.media.release(Uri.parse(it)) }
                    }
                }
                mutable.value = mutable.value.copy(sources = accepted)
                documentsReady = false
                documentsComplete = false
                val remaining = mutable.value.videoIndex - (previous - accepted)
                publishFeed(queue.retain(remaining.keys), remaining)
            }
            if (failed) mutable.value = mutable.value.copy(message = R.string.local_only_rejected)
            ingestionJob = null
            refresh()
        }
    }

    fun preferences(value: Preferences) {
        val retryFormats = value.lowResource != mutable.value.preferences.lowResource
        mutable.value = mutable.value.copy(preferences = value)
        val epoch = storageEpoch
        viewModelScope.launch(Dispatchers.IO) {
            io.withLock { if (storageEpoch == epoch) app.store.save(mutable.value.preferences) }
        }
        if (!value.rememberSession) {
            saved = null
            mutable.value = mutable.value.copy(resumeAvailable = false)
        }
        if (retryFormats) {
            rejected.clear()
            requestMore()
        }
    }

    fun filter(value: LibraryFilter) {
        if (value == mutable.value.filter) return
        mutable.value = mutable.value.copy(filter = value, resumeAvailable = false)
        shuffle(resetSession = false)
    }

    fun flag(key: String, favorite: Boolean? = null, hidden: Boolean? = null, liked: Boolean? = null) {
        val current = mutable.value
        val old = current.flags[key] ?: VideoFlag()
        val flags = current.flags + (key to old.copy(favorite = favorite ?: old.favorite, hidden = hidden ?: old.hidden, liked = liked ?: old.liked))
        mutable.value = current.copy(flags = flags)
        if (hidden == true || favorite == false && current.filter.favorites) {
            invalidateFeedRequest()
            publishFeed(queue.retain(current.videoIndex.keys - key), current.videoIndex)
        }
        val epoch = storageEpoch
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                io.withLock {
                    if (storageEpoch == epoch && mutable.value.flags == flags) {
                        app.store.setFlags(flags)
                        if (favorite != null || hidden != null) app.catalog.setFlags(flags)
                    }
                }
            }
            if (favorite != null || hidden != null) catalogChanged()
        }
    }

    fun play(video: Video) {
        invalidateFeedRequest()
        saved = null
        rank = Random.nextLong()
        position = 0L
        publishFeed(queue.reset(listOf(video.key)), mapOf(video.key to video))
        mutable.value = mutable.value.copy(resumeAvailable = false, playbackToken = mutable.value.playbackToken + 1)
        requestMore()
    }

    fun shuffle() = shuffle(resetSession = true)

    private fun shuffle(resetSession: Boolean) {
        invalidateFeedRequest()
        rank = Random.nextLong()
        if (resetSession) saved = null
        publishFeed(queue.reset(), emptyMap())
        mutable.value = mutable.value.copy(resumeAvailable = false, playbackToken = mutable.value.playbackToken + 1)
        requestMore()
    }

    fun selectPage(page: Int) {
        val current = mutable.value
        val next = queue.select(page)
        if (current.current?.key != next.entries.getOrNull(next.index)) {
            position = 0L
            saved = null
            mutable.value = current.copy(resumeAvailable = false)
        }
        publishFeed(next, current.videoIndex)
        requestMore()
    }

    fun resume() {
        val session = saved ?: return
        val focused = session.queue.entries.getOrNull(session.queue.index) ?: return
        val mark = effectiveMark()
        val doc = documentsReady
        val filter = mutable.value.filter
        val revision = feedRevision
        viewModelScope.launch {
            val sliceStart = (session.queue.index - 12).coerceAtLeast(0)
            val keys = session.queue.entries.drop(sliceStart).take(30)
            val live = withContext(Dispatchers.IO) {
                keys.distinct().mapNotNull { app.catalog.find(it, mark, doc, filter)?.video }.associateBy { it.key }
            }
            if (revision != feedRevision || saved !== session || focused !in live) return@launch
            invalidateFeedRequest()
            val resolvedKeys = keys.filter { it in live }
            val index = keys.take(session.queue.index - sliceStart).count { it in live }
            publishFeed(queue.reset(resolvedKeys, index), live)
            position = session.positionMs
            saved = null
            mutable.value = mutable.value.copy(restorePosition = position, resumeAvailable = false,
                playbackToken = mutable.value.playbackToken + 1)
            requestMore()
        }
    }

    fun checkpointForKey(key: String?, positionMs: Long) {
        if (key != null && key == mutable.value.current?.key) checkpoint(positionMs)
    }

    private fun checkpoint(positionMs: Long) {
        position = positionMs.coerceAtLeast(0)
        val current = mutable.value
        if (!current.preferences.rememberSession || saved != null || current.queue.entries.isEmpty()) return
        val session = Session(current.queue, position)
        val epoch = storageEpoch
        val revision = ++checkpointRevision
        viewModelScope.launch(Dispatchers.IO) {
            io.withLock {
                if (storageEpoch == epoch && revision == checkpointRevision && mutable.value.preferences.rememberSession) {
                    try { app.store.saveSession(session) } catch (_: IOException) { }
                }
            }
        }
    }

    fun consumeMessage() { mutable.value = mutable.value.copy(message = null) }

    fun forgetSources() {
        val old = mutable.value.sources
        ingestionJob?.cancel()
        scanJob?.cancel()
        scanJob = null
        documentsReady = false
        documentsComplete = false
        mutable.value = mutable.value.copy(sources = emptySet())
        val remaining = mutable.value.videoIndex - old
        publishFeed(queue.retain(remaining.keys), remaining)
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                io.withLock {
                    app.store.setSources(emptySet())
                    old.forEach { app.media.release(Uri.parse(it)) }
                    app.catalog.clearScope(document = true)
                }
            }
            catalogChanged()
            refresh()
        }
    }

    fun clear(onComplete: () -> Unit) {
        if (resetting) return
        resetting = true
        storageEpoch++
        invalidateFeedRequest()
        viewModelScope.launch {
            scanJob?.cancelAndJoin()
            scanJob = null
            ingestionJob?.cancelAndJoin()
            withContext(Dispatchers.IO) {
                io.withLock {
                    app.store.clear()
                    app.catalog.clear()
                    app.comments.clear()
                    app.media.releaseAll()
                    app.thumbnails.clear()
                    app.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                }
            }
            galleryMark = null
            documentsReady = false
            documentsComplete = false
            refreshQueued = false
            forceQueued = false
            rejected.clear()
            saved = null
            position = 0L
            mutable.value = AppState(loaded = true, queue = queue.reset())
            resetting = false
            onComplete()
        }
    }
}
