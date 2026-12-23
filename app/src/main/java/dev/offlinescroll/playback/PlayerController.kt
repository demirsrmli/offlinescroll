package dev.offlinescroll.playback

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.ContentDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.ui.PlayerView
import dev.offlinescroll.R
import dev.offlinescroll.data.LocalMedia
import dev.offlinescroll.data.Preferences

/** One player and one persistent TextureView host; pages never own video surfaces. */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class, androidx.media3.common.util.ExperimentalApi::class])
class PlayerController(
    private val context: Context,
    private val media: LocalMedia,
    private val checkpoint: (String?, Long) -> Unit,
) {
    var player: ExoPlayer? by mutableStateOf(null)
        private set
    var failedKey: String? by mutableStateOf(null)
        private set
    var error: Int? by mutableStateOf(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set
    var firstFrame by mutableStateOf(false)
        private set
    var pausedByUser by mutableStateOf(false)
        private set
    internal var boundHost: PlayerView? = null
        private set
    private val readiness = PlaybackReadiness()
    private var key: String? = null
    private var position = 0L
    private var preferences = Preferences()
    private var token = -1
    private var selector: DefaultTrackSelector? = null
    var onEnded: () -> Unit = {}
    val waitingForFrame get() = player != null && key != null && !firstFrame && error == null

    fun bindHost(next: PlayerView?) {
        val previous = boundHost
        if (previous !== next) {
            val active = player
            if (active != null) PlayerView.switchTargetView(active, previous, next)
            else { previous?.player = null; next?.player = null }
            boundHost = next
        } else if (next?.player !== player) {
            next?.player = player
        }
        readiness.attached = next?.isAttachedToWindow == true
        if (next == null) {
            readiness.invalidate()
            firstFrame = false
        }
        applyPlaybackIntent()
    }

    fun start() {
        if (player != null) return
        val renderers = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            .experimentalSetEnableMediaCodecVideoRendererPrewarming(false)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector { mime, secure, tunneling ->
                val codecs = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
                if (mime.startsWith("video/")) codecs.sortedBy { it.softwareOnly } else codecs
            }
        val buffers = DefaultLoadControl.Builder().setBufferDurationsMs(1_000, 5_000, 250, 500)
            .setTargetBufferBytes(if (preferences.lowResource) 4 * 1024 * 1024 else 12 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false).setBackBuffer(0, false).build()
        val sources = ProgressiveMediaSource.Factory(DataSource.Factory { StrictLocalDataSource(context, media) })
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(0))
        val tracks = DefaultTrackSelector(context)
        selector = tracks
        val active = ExoPlayer.Builder(context, renderers).setTrackSelector(tracks)
            .setUsePlatformDiagnostics(false).setLoadControl(buffers).setMediaSourceFactory(sources).build()
        player = active
        active.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        active.setHandleAudioBecomingNoisy(true)
        active.setWakeMode(C.WAKE_MODE_NONE)
        // A short-video feed must not repeatedly change display modes to each clip's frame rate.
        active.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
        active.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (player === active) playing = isPlaying }
            override fun onPlaybackStateChanged(state: Int) {
                if (player !== active) return
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY && !active.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) {
                    rejectFormat(active)
                    return
                }
                if (state == Player.STATE_ENDED && preferences.autoNext) onEnded()
            }
            override fun onTracksChanged(tracks: Tracks) {
                if (player !== active) return
                tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.forEach { group ->
                    for (index in 0 until group.length) {
                        val format = group.getTrackFormat(index)
                        if (group.isTrackSelected(index) && !VideoBudget.accepts(format.width, format.height, preferences.lowResource)) {
                            rejectFormat(active)
                            return
                        }
                    }
                }
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (player === active && !VideoBudget.accepts(videoSize.width, videoSize.height, preferences.lowResource)) rejectFormat(active)
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (player !== active) return
                if (!playWhenReady && (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ||
                        reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)) {
                    readiness.wantsPlay = false
                    pausedByUser = true
                }
            }
            override fun onPlayerError(exception: PlaybackException) {
                if (player !== active) return
                error = when (exception.errorCode) {
                    PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> R.string.access_expired
                    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> R.string.video_unavailable
                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES -> R.string.format_unsupported
                    else -> R.string.video_unavailable
                }
                if (exception.errorCode in setOf(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
                    PlaybackException.ERROR_CODE_IO_NO_PERMISSION, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, PlaybackException.ERROR_CODE_DECODING_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES)
                    || generateSequence<Throwable>(exception) { it.cause }.any { it is java.io.FileNotFoundException || it is SecurityException }) failedKey = key
                active.pause(); active.stop(); buffering = false; firstFrame = false
            }
        })
        active.addAnalyticsListener(object : AnalyticsListener {
            override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
                val timeline = eventTime.timeline
                if (timeline.isEmpty || eventTime.windowIndex !in 0 until timeline.windowCount) return
                val renderedId = timeline.getWindow(eventTime.windowIndex, Timeline.Window()).mediaItem.mediaId
                if (player === active && error == null && readiness.rendered(renderedId)) {
                    firstFrame = true
                    applyPlaybackIntent()
                }
            }
        })
        configure(preferences)
        boundHost?.player = active
        readiness.attached = boundHost?.isAttachedToWindow == true
        key?.let { load(it, position) }
    }

    fun hostAttachmentChanged(view: PlayerView, attached: Boolean) {
        if (boundHost !== view) return
        if (!attached) {
            readiness.invalidate()
            firstFrame = false
            applyPlaybackIntent()
        } else {
            readiness.attached = true
            key?.let { if (player != null) load(it, player?.currentPosition ?: position) }
        }
    }

    fun configure(value: Preferences) {
        preferences = value
        player?.let { active ->
            active.volume = if (value.muted) 0f else 1f
            active.repeatMode = if (value.autoNext) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
            active.setPlaybackSpeed(value.speed)
            selector?.let { tracks -> tracks.parameters = tracks.buildUponParameters()
                .setMaxVideoSize(VideoBudget.maxEdge(value.lowResource), VideoBudget.maxEdge(value.lowResource))
                .setMaxVideoBitrate(if (value.lowResource) 20_000_000 else 60_000_000)
                .setExceedVideoConstraintsIfNecessary(false).build() }
            active.videoFormat?.let { if (!VideoBudget.accepts(it.width, it.height, value.lowResource)) rejectFormat(active) }
        }
    }

    private fun rejectFormat(active: ExoPlayer) {
        if (player !== active || error != null) return
        error = R.string.format_unsupported
        failedKey = key
        active.pause(); active.stop()
        buffering = false; firstFrame = false
    }

    fun select(nextKey: String?, startPosition: Long, generation: Int) {
        if (nextKey == key && generation == token) return
        checkpoint(key, player?.currentPosition ?: position)
        token = generation; key = nextKey; position = startPosition
        readiness.wantsPlay = true; pausedByUser = false; firstFrame = false; error = null; failedKey = null
        player?.let { active ->
            active.pause(); active.stop(); active.clearMediaItems()
            if (nextKey != null) load(nextKey, startPosition)
        }
    }

    private fun load(nextKey: String, startPosition: Long) {
        val uri = Uri.parse(nextKey)
        firstFrame = false
        val mediaId = readiness.begin()
        readiness.attached = boundHost?.isAttachedToWindow == true
        // StrictLocalDataSource checks the descriptor on the playback loader thread.
        player?.apply {
            playWhenReady = false
            setMediaItem(MediaItem.Builder().setUri(uri).setMediaId(mediaId).build(), startPosition.coerceAtLeast(0))
            prepare()
        }
    }

    private fun applyPlaybackIntent() { player?.playWhenReady = readiness.canPlay && error == null }
    fun toggle() {
        readiness.wantsPlay = !readiness.wantsPlay
        pausedByUser = !readiness.wantsPlay
        applyPlaybackIntent()
    }
    fun pauseForScroll() { readiness.paging = true; applyPlaybackIntent() }
    fun resumeAfterScroll() { readiness.paging = false; applyPlaybackIntent() }
    fun seekTo(value: Long) { player?.let { it.seekTo(value.coerceIn(0, it.duration.coerceAtLeast(0))) } }
    fun seekBy(value: Long) { player?.let { seekTo(it.currentPosition + value) } }
    fun retry() { error = null; readiness.wantsPlay = true; pausedByUser = false; key?.let { load(it, position) } }
    fun timeout() { player?.stop(); error = R.string.video_unavailable; buffering = false; firstFrame = false }
    fun close() {
        val active = player ?: return
        position = active.currentPosition.coerceAtLeast(0)
        checkpoint(key, position)
        active.pause()
        boundHost?.player = null
        active.clearVideoSurface(); active.release()
        player = null; selector = null
        readiness.invalidate()
        playing = false; buffering = false; firstFrame = false
    }
}

/** This boundary has no HTTP, file-path, asset, socket, or fallback branch. */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
private class StrictLocalDataSource(context: Context, private val media: LocalMedia) : DataSource {
    private val delegate = ContentDataSource(context)
    override fun open(dataSpec: DataSpec): Long {
        try { media.assertLocalReadable(dataSpec.uri) }
        catch (exception: Exception) { throw java.io.IOException("Local video is unavailable", exception) }
        return delegate.open(dataSpec)
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int) = delegate.read(buffer, offset, length)
    override fun getUri(): Uri? = delegate.uri
    override fun close() = delegate.close()
    override fun addTransferListener(transferListener: TransferListener) = delegate.addTransferListener(transferListener)
}
