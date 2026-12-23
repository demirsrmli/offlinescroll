package dev.offlinescroll

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import dev.offlinescroll.data.*
import dev.offlinescroll.ui.FeedScreen
import dev.offlinescroll.ui.OfflineTheme
import org.junit.Assert.*
import org.junit.rules.ExternalResource
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Native UI rendering and surface identity; hardware decoding requires separate device testing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w432dp-h960dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
class UiSmokeTest {
    @get:Rule(order = 0) val cleanRecords = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<OfflineScrollApplication>()
            app.store.clear()
            app.getSharedPreferences("app_language", 0).edit().clear().commit()
        }
    }
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    private fun screenshot(name: String) {
        val output = File("build/robolectric-screenshots/$name.png")
        output.parentFile?.mkdirs()
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            // Native-graphics Robolectric has no GPU TextureLayer. Unavailable test media is black.
            val surfaces = hosts(view).mapNotNull { it.videoSurfaceView }
            val visibility = surfaces.map { it.visibility }
            try {
                surfaces.forEach { it.visibility = View.INVISIBLE }
                view.draw(Canvas(bitmap))
                output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } finally { surfaces.forEachIndexed { index, surface -> surface.visibility = visibility[index] } }
        }
    }
    private fun awaitAndroid(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (!condition() && System.nanoTime() < deadline) {
            org.robolectric.shadows.ShadowLooper.getAllLoopers().toList().forEach { looper ->
                val shadow = org.robolectric.Shadows.shadowOf(looper)
                if (shadow.isPaused) shadow.idleFor(java.time.Duration.ofMillis(16))
            }
            compose.mainClock.advanceTimeByFrame()
            Thread.sleep(10)
        }
        assertTrue("Android asynchronous state did not settle", condition())
    }
    private var prepared = false
    private fun welcomeReady() {
        if (!prepared) {
            val model = androidx.lifecycle.ViewModelProvider(compose.activity)[AppViewModel::class.java]
            awaitAndroid { model.state.value.loaded }
            var reset = false
            compose.runOnUiThread { model.clear { reset = true } }
            awaitAndroid { reset }
            prepared = true
            compose.onNodeWithText("Language").assertExists()
            compose.onNodeWithText("Continue").performScrollTo().performClick()
        }
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodesWithText("Let's start").fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.advanceTimeBy(64)
        compose.waitForIdle()
    }
    private fun start() {
        welcomeReady()
        compose.onNodeWithText("Let's start").performScrollTo().performClick()
        compose.onNodeWithText("Allow video access").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Not now").performScrollTo().performClick()
    }

    @Test fun welcomeExplainsOfflineBehaviorThenOffersBothSourcePaths() {
        welcomeReady()
        compose.onNodeWithText("Completely offline").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Let's start").performScrollTo().assertIsDisplayed()
        screenshot("Welcome")
        start()
        compose.onNodeWithText("Choose videos").assertIsDisplayed()
        compose.onNodeWithText("Browse device videos").assertIsDisplayed()
        screenshot("Source_selection")
    }
    @Test fun settingsRemainAvailableWithoutMediaPermission() {
        start()
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Playback").assertExists()
        compose.onNodeWithText("Automatically play next video").assertIsDisplayed()
        screenshot("Settings")
    }
    @Test fun emptyLibraryOffersSourceManagement() {
        start()
        compose.onNodeWithText("Library").performClick()
        compose.onNodeWithText("No videos found").assertIsDisplayed()
        compose.onNodeWithText("Manage sources").assertIsDisplayed()
        screenshot("Library_empty")
    }
    @Test fun largeSystemTextKeepsWelcomeAndSourceActionsAvailable() {
        compose.runOnUiThread {
            val resources = compose.activity.resources
            val configuration = android.content.res.Configuration(resources.configuration)
            configuration.fontScale = 1.5f
            @Suppress("DEPRECATION") resources.updateConfiguration(configuration, resources.displayMetrics)
        }
        compose.activityRule.scenario.recreate()
        welcomeReady()
        compose.onNodeWithText("Let's start").performScrollTo().assertIsDisplayed()
        screenshot("Welcome_large_text")
        start()
        compose.onNodeWithText("Choose videos").assertIsDisplayed()
        compose.onNodeWithText("Browse device videos").assertIsDisplayed()
        screenshot("Source_selection_large_text")
    }
    private fun hosts(view: View): List<PlayerView> = buildList {
        if (view is PlayerView) add(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) addAll(hosts(view.getChildAt(i)))
    }
    @Test fun feedKeepsOneTextureAcrossPagingReshuffleAndLocalReactions() {
        val videos = List(3) { Video("content://media/external/video/media/${it + 1}", "Sample_${it + 1}.mp4", "Samples", 8_000) }
        val state = mutableStateOf(AppState(loaded = true, videos = videos,
            preferences = Preferences(introSeen = true), queue = QueueSnapshot(videos.map { it.key }, 0)))
        compose.runOnUiThread {
            compose.activity.setContent { OfflineTheme {
                FeedScreen(state.value,
                    onPage = { state.value = state.value.copy(queue = state.value.queue.copy(index = it)) },
                    onCheckpoint = { _, _ -> }, onPreferences = { state.value = state.value.copy(preferences = it) },
                    onFavorite = { key, value -> state.value = state.value.copy(flags = state.value.flags + (key to (state.value.flags[key] ?: VideoFlag()).copy(favorite = value))) },
                    onLike = { key, value -> state.value = state.value.copy(flags = state.value.flags + (key to (state.value.flags[key] ?: VideoFlag()).copy(liked = value))) },
                    onHide = {}, onShuffle = {
                        state.value = state.value.copy(queue = QueueSnapshot(state.value.queue.entries.reversed(), 0, state.value.queue.anchor + 1), playbackToken = state.value.playbackToken + 1)
                    }, onSources = {})
            } }
        }
        compose.waitForIdle()
        var original: PlayerView? = null
        compose.runOnUiThread {
            val all = hosts(compose.activity.window.decorView)
            assertEquals(1, all.size); original = all.single()
            assertTrue(original!!.videoSurfaceView is TextureView)
            assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT, original!!.resizeMode)
        }
        compose.onNodeWithTag("feed_video_host").assertExists()
        compose.onNodeWithContentDescription("Forward 10 seconds").assertDoesNotExist()
        compose.onNodeWithContentDescription("Previous video").assertDoesNotExist()
        compose.onNodeWithContentDescription("Like").performClick()
        compose.onNodeWithContentDescription("Add to favorites").performClick()
        compose.runOnIdle {
            val flags = state.value.flags.getValue(videos[0].key)
            assertTrue(flags.liked); assertTrue(flags.favorite)
        }
        repeat(4) {
            compose.onNodeWithTag("feed_pager").performTouchInput { swipeUp(durationMillis = 180) }
            compose.onNodeWithTag("feed_pager").performTouchInput { swipeDown(durationMillis = 180) }
        }
        compose.onNodeWithContentDescription("Reshuffle").performClick()
        compose.waitForIdle()
        compose.runOnUiThread {
            val all = hosts(compose.activity.window.decorView)
            assertEquals(1, all.size); assertSame(original, all.single())
        }
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        compose.runOnUiThread { assertEquals(0f, compose.activity.window.attributes.preferredRefreshRate, 0f) }
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        compose.waitForIdle()
        compose.runOnUiThread {
            assertSame(original, hosts(compose.activity.window.decorView).single())
        }
        val stage = compose.onNodeWithTag("portrait_stage").fetchSemanticsNode().boundsInRoot
        assertEquals(9f / 16f, stage.width / stage.height, 0.01f)
        screenshot("Feed_unavailable_test_source")
    }
}
