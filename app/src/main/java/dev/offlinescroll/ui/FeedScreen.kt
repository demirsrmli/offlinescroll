@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.offlinescroll.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.view.LayoutInflater
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import dev.offlinescroll.AppState
import dev.offlinescroll.OfflineScrollApplication
import dev.offlinescroll.R
import dev.offlinescroll.data.Preferences
import dev.offlinescroll.data.Video
import dev.offlinescroll.playback.PlayerController
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
@Composable
fun FeedScreen(
    state: AppState, onPage: (Int) -> Unit, onCheckpoint: (String?, Long) -> Unit,
    onPreferences: (Preferences) -> Unit, onFavorite: (String, Boolean) -> Unit,
    onLike: (String, Boolean) -> Unit, onHide: (String) -> Unit, onShuffle: () -> Unit, onSources: () -> Unit,
    onUnavailable: (String) -> Unit = {},
) {
    if (state.queue.entries.isEmpty()) {
        EmptyState(stringResource(R.string.no_videos_found), actionLabel = stringResource(R.string.manage_sources), action = onSources)
        return
    }
    val context = LocalContext.current
    val app = context.applicationContext as OfflineScrollApplication
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val checkpoint by rememberUpdatedState(onCheckpoint)
    val pageSelected by rememberUpdatedState(onPage)
    val current = state.current
    var commentsOpen by androidx.compose.runtime.saveable.rememberSaveable(current?.identity) { mutableStateOf(false) }
    var commentsRevision by remember { mutableIntStateOf(0) }
    val commentsCount by produceState(0, current?.identity, commentsRevision) {
        value = withContext(Dispatchers.IO) { current?.let { runCatching { app.comments.count(it.identity) }.getOrDefault(0) } ?: 0 }
    }
    val latestCurrent by rememberUpdatedState(current)
    val latestLike by rememberUpdatedState(onLike)
    val controller = remember { PlayerController(context, app.media) { key, position -> checkpoint(key, position) } }
    val scope = rememberCoroutineScope()
    var options by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var speed by remember { mutableStateOf(false) }
    var elapsed by remember { mutableLongStateOf(0) }
    var scrubbing by remember(current?.key) { mutableStateOf(false) }
    var duration by remember { mutableLongStateOf(0) }
    var showSpinner by remember { mutableStateOf(false) }
    val preferences = state.preferences.copy(lowResource = state.preferences.lowResource || state.pressure)

    var heartPulse by remember(current?.key) { mutableIntStateOf(0) }
    var showHeart by remember(current?.key) { mutableStateOf(false) }
    LaunchedEffect(heartPulse) {
        if (heartPulse > 0 && !preferences.lowResource) {
            showHeart = true
            delay(420)
            showHeart = false
        }
    }
    LaunchedEffect(controller.failedKey) { controller.failedKey?.let(onUnavailable) }
    var sharing by remember { mutableStateOf(false) }
    val share: () -> Unit = {
        if (!sharing && current != null) {
            sharing = true
            scope.launch {
                try {
                    val send = app.media.shareIntent(current)
                    if (latestCurrent?.key == current.key && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        context.startActivity(Intent.createChooser(send, context.getString(R.string.share_video)))
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) {
                    android.widget.Toast.makeText(context, R.string.share_failed, android.widget.Toast.LENGTH_SHORT).show()
                } finally { sharing = false }
            }
        }
    }

    DisposableEffect(controller, lifecycle) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) { if (intent?.action == Intent.ACTION_SCREEN_OFF) controller.close() }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> controller.start()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> controller.close()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        controller.configure(preferences)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) controller.start()
        onDispose { lifecycle.removeObserver(observer); context.unregisterReceiver(receiver); controller.close() }
    }
    LaunchedEffect(preferences) { controller.configure(preferences) }
    LaunchedEffect(current?.key, state.playbackToken) { controller.select(current?.key, state.restorePosition, state.playbackToken) }
    LaunchedEffect(options, controller.player) {
        if (options) while (true) {
            controller.player?.let { if (!scrubbing) elapsed = it.currentPosition.coerceAtLeast(0); duration = it.duration.coerceAtLeast(0) }
            delay(500)
        }
    }
    LaunchedEffect(controller.player, current?.key, state.preferences.rememberSession) {
        val active = controller.player ?: return@LaunchedEffect
        if (state.preferences.rememberSession) while (true) {
            delay(5_000)
            if (active.isPlaying) checkpoint(current?.key, active.currentPosition)
        }
    }
    LaunchedEffect(controller.waitingForFrame, controller.buffering, current?.key) {
        showSpinner = false
        if (controller.waitingForFrame || controller.buffering) {
            delay(650)
            showSpinner = true
            delay(11_350)
            if (controller.waitingForFrame || controller.buffering) controller.timeout()
        }
    }
    val playLabel = stringResource(if (controller.pausedByUser) R.string.play else R.string.pause)
    val nextLabel = stringResource(R.string.next_video)
    val previousLabel = stringResource(R.string.previous_video)
    var scrollingPager by remember { mutableStateOf<PagerState?>(null) }
    val focusedPage by rememberUpdatedState(state.queue.index)

    // This node is deliberately outside key(queue.anchor) and outside every pager page.
    Box(Modifier.fillMaxSize().background(Mono.Black).testTag("feed")) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val width = minOf(maxWidth, maxHeight * (9f / 16f))
            Box(Modifier.size(width, width * (16f / 9f)).clipToBounds().testTag("portrait_stage")) {
                FeedVideoHost(controller, state.preferences.fill, Modifier.fillMaxSize().graphicsLayer {
                    val offset = scrollingPager?.let { (it.currentPage - focusedPage) + it.currentPageOffsetFraction } ?: 0f
                    translationY = -offset * size.height
                })
            }
        }
        key(state.queue.anchor) {
            val pager = rememberPagerState(initialPage = state.queue.index, pageCount = { state.queue.entries.size })
            val next: () -> Unit = {
                if (pager.currentPage < pager.pageCount - 1) scope.launch {
                    pager.animateScrollToPage(pager.currentPage + 1, animationSpec = tween(240, easing = FastOutSlowInEasing))
                } else if (pager.pageCount == 1) controller.seekTo(0)
            }
            val previous: () -> Unit = {
                if (pager.currentPage > 0) scope.launch {
                    pager.animateScrollToPage(pager.currentPage - 1, animationSpec = tween(240, easing = FastOutSlowInEasing))
                }
            }
            DisposableEffect(controller, pager) { controller.onEnded = next; onDispose { controller.onEnded = {} } }
            LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { pageSelected(it) } }
            LaunchedEffect(pager.isScrollInProgress, commentsOpen) { if (pager.isScrollInProgress || commentsOpen) controller.pauseForScroll() else controller.resumeAfterScroll() }
            DisposableEffect(pager) {
                scrollingPager = pager
                onDispose { if (scrollingPager === pager) scrollingPager = null }
            }
            VerticalPager(state = pager, beyondViewportPageCount = if (preferences.lowResource) 0 else 1,
                flingBehavior = PagerDefaults.flingBehavior(state = pager, snapAnimationSpec = tween(240, easing = FastOutSlowInEasing)),
                modifier = Modifier.fillMaxSize().testTag("feed_pager").semantics {
                    customActions = listOf(CustomAccessibilityAction(nextLabel) { next(); true },
                        CustomAccessibilityAction(previousLabel) { previous(); true })
                }) { page ->
                val video = state.queue.entries.getOrNull(page)?.let(state.videoIndex::get)
                Box(Modifier.fillMaxSize().pointerInput(controller) {
                    detectTapGestures(onTap = { controller.toggle() }, onDoubleTap = {
                        latestCurrent?.let { latestLike(it.key, true); heartPulse++ }
                    })
                }.semantics {
                    contentDescription = playLabel
                    onClick(playLabel) { controller.toggle(); true }
                }, contentAlignment = Alignment.Center) {
                    if (video != null && !preferences.lowResource) {
                        val preview by produceState<android.graphics.Bitmap?>(null, video) { value = app.thumbnails.load(video, true) }
                        if (page != focusedPage || !controller.firstFrame) preview?.let {
                            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                val w = minOf(maxWidth, maxHeight * (9f / 16f))
                                Image(it.asImageBitmap(), null, Modifier.size(w, w * (16f / 9f)).background(Mono.Black),
                                    contentScale = if (state.preferences.fill) ContentScale.Crop else ContentScale.Fit)
                            }
                        }
                    }
                }
            }
            AnimatedVisibility(showHeart, modifier = Modifier.align(Alignment.Center),
                enter = fadeIn(tween(95)) + scaleIn(tween(150), initialScale = 0.72f),
                exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 1.08f)) {
                Icon(painterResource(R.drawable.ic_heart_liked_video), null, Modifier.size(66.dp), tint = Mono.White)
            }
            if (controller.pausedByUser && controller.error == null) {
                Icon(painterResource(R.drawable.ic_play_video), null, Modifier.align(Alignment.Center).size(40.dp), tint = Color.Unspecified)
            }
            if (showSpinner && !pager.isScrollInProgress && controller.error == null) {
                CircularProgressIndicator(Modifier.align(Alignment.BottomStart).padding(20.dp).size(20.dp), color = Mono.White, strokeWidth = 2.dp)
            }
            if (controller.error != null) {
                Column(Modifier.align(Alignment.Center).padding(horizontal = 32.dp).background(Mono.Black).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(controller.error!!), color = Mono.White, style = MaterialTheme.typography.bodyLarge)
                    TextButton(onClick = controller::retry, colors = ButtonDefaults.textButtonColors(contentColor = Mono.White)) { Text(stringResource(R.string.retry)) }
                    TextButton(onClick = next, colors = ButtonDefaults.textButtonColors(contentColor = Mono.White)) { Text(stringResource(R.string.skip_video)) }
                    TextButton(onClick = onSources, colors = ButtonDefaults.textButtonColors(contentColor = Mono.White)) { Text(stringResource(R.string.choose_again)) }
                }
            }
            Row(Modifier.align(Alignment.TopEnd).padding(8.dp).testTag("transparent_feed_header")) {
                VideoAction(R.drawable.ic_shuffle_video, stringResource(R.string.reshuffle), action = onShuffle)
                VideoAction(R.drawable.ic_more_video, stringResource(R.string.video_options)) { options = true }
            }
            val flag = state.flags[current?.key]
            val rail: @Composable () -> Unit = {
                VideoRailAction(if (flag?.liked == true) R.drawable.ic_heart_liked_video else R.drawable.ic_heart_video,
                    stringResource(if (flag?.liked == true) R.string.unlike else R.string.like),
                    stringResource(if (flag?.liked == true) R.string.liked else R.string.like), flag?.liked == true) {
                    current?.let { onLike(it.key, flag?.liked != true) }
                }
                VideoRailAction(if (flag?.favorite == true) R.drawable.ic_bookmark_saved else R.drawable.ic_bookmark,
                    stringResource(if (flag?.favorite == true) R.string.favorite_remove else R.string.favorite_add),
                    stringResource(if (flag?.favorite == true) R.string.saved else R.string.save), flag?.favorite == true) {
                    current?.let { onFavorite(it.key, flag?.favorite != true) }
                }
                VideoRailAction(R.drawable.ic_comment_video, stringResource(R.string.comment_accessibility, commentsCount),
                    commentsCount.toString(), false) { commentsOpen = current != null }
                VideoAction(R.drawable.ic_share_video, stringResource(R.string.share_video), action = share)
                VideoAction(if (state.preferences.muted) R.drawable.ic_mute_video else R.drawable.ic_volume_video,
                    stringResource(if (state.preferences.muted) R.string.unmute else R.string.mute)) {
                    onPreferences(state.preferences.copy(muted = !state.preferences.muted))
                }
            }
            if (LocalConfiguration.current.screenHeightDp < 615) Row(Modifier.align(Alignment.BottomEnd).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically) { rail() }
            else Column(Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) { rail() }
            if (options && current != null) ModalBottomSheet(onDismissRequest = { options = false }, containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                    SectionLabel(stringResource(R.string.playback))
                    Slider(value = elapsed.toFloat().coerceIn(0f, duration.coerceAtLeast(1).toFloat()),
                        onValueChange = { scrubbing = true; elapsed = it.toLong() },
                        onValueChangeFinished = { controller.seekTo(elapsed); scrubbing = false },
                        valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).semantics { contentDescription = context.getString(R.string.progress) })
                    Text(stringResource(R.string.position_label, timeLabel(elapsed), timeLabel(duration)), Modifier.padding(horizontal = 20.dp))
                    ListRow(stringResource(R.string.seek_backward)) { controller.seekBy(-10_000) }
                    ListRow(stringResource(R.string.seek_forward)) { controller.seekBy(10_000) }
                    ListRow(nextLabel) { next(); options = false }
                    if (pager.currentPage > 0) ListRow(previousLabel) { previous(); options = false }
                    ListRow(stringResource(R.string.playback_speed)) { speed = true; options = false }
                    ListRow(stringResource(if (state.preferences.fill) R.string.fit_video else R.string.fill_screen)) {
                        onPreferences(state.preferences.copy(fill = !state.preferences.fill)); options = false
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ListRow(stringResource(if (flag?.liked == true) R.string.unlike else R.string.like), icon = R.drawable.ic_heart) { onLike(current.key, flag?.liked != true); options = false }
                    ListRow(stringResource(if (flag?.favorite == true) R.string.favorite_remove else R.string.favorite_add), stringResource(R.string.save_local_hint)) { onFavorite(current.key, flag?.favorite != true); options = false }
                    ListRow(stringResource(R.string.share_video), icon = R.drawable.ic_share_video) { options = false; share() }
                    ListRow(stringResource(R.string.hide_video), icon = R.drawable.ic_eye_off) { onHide(current.key); options = false }
                    ListRow(stringResource(R.string.video_details), icon = R.drawable.ic_info) { details = true; options = false }
                }
            }
        }
    }
    if (commentsOpen && current != null) key(current.identity) {
        VideoCommentsSheet(current, app.comments, { commentsRevision++ }, { commentsOpen = false })
    }
    if (speed) ChoiceDialog(stringResource(R.string.playback_speed), { speed = false }) {
        listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { value ->
            ListRow(stringResource(R.string.speed_value, value.toString()), icon = if (state.preferences.speed == value) R.drawable.ic_check else null) {
                onPreferences(state.preferences.copy(speed = value)); speed = false
            }
        }
    }
    if (details && current != null) VideoDetails(current) { details = false }
}

@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
@Composable
internal fun FeedVideoHost(controller: PlayerController, fill: Boolean, modifier: Modifier = Modifier) {
    AndroidView(factory = { context ->
        (LayoutInflater.from(context).inflate(R.layout.feed_player, null) as PlayerView).also { view ->
            controller.bindHost(view)
            view.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(attached: android.view.View) { controller.hostAttachmentChanged(view, true) }
                override fun onViewDetachedFromWindow(detached: android.view.View) { controller.hostAttachmentChanged(view, false) }
            })
        }
    }, update = { view ->
        controller.bindHost(view)
        view.resizeMode = if (fill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
        view.keepScreenOn = controller.playing
    }, onRelease = { view ->
        // A stale disposal must never detach a newer host.
        if (controller.boundHost === view) controller.bindHost(null)
        view.player = null; view.keepScreenOn = false
    }, modifier = modifier.testTag("feed_video_host"))
}

@Composable
private fun VideoAction(icon: Int, label: String, selected: Boolean? = null, action: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.87f else 1f, tween(120), label = "action press")
    IconButton(onClick = action, interactionSource = interaction, modifier = Modifier.size(48.dp).semantics {
        if (selected != null) this.selected = selected
    }) {
        Box(Modifier.size(38.dp).graphicsLayer { scaleX = scale; scaleY = scale }
            .background(Color.Black.copy(alpha = 0.36f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), label, Modifier.size(25.dp), tint = Color.Unspecified)
        }
    }
}

@Composable
private fun VideoRailAction(icon: Int, label: String, caption: String, selected: Boolean, action: () -> Unit) {
    Column(Modifier.widthIn(min = 64.dp, max = 88.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        VideoAction(icon, label, selected, action)
        Text(caption, color = Mono.White, style = MaterialTheme.typography.labelSmall.copy(shadow = Shadow(Mono.Black, blurRadius = 3f)))
    }
}

@Composable
private fun VideoDetails(video: Video, onDismiss: () -> Unit) {
    ChoiceDialog(stringResource(R.string.video_details), onDismiss) {
        Text(stringResource(R.string.details_name), style = MaterialTheme.typography.labelLarge)
        Text(video.name, Modifier.padding(bottom = 16.dp), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.folder_label, folderTitle(video.folder)))
        Text(stringResource(R.string.duration_label, timeLabel(video.durationMs)))
        Text(stringResource(R.string.size_label, android.text.format.Formatter.formatShortFileSize(LocalContext.current, video.sizeBytes)))
    }
}
