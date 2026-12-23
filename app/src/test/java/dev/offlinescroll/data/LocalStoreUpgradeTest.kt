package dev.offlinescroll.data

import android.content.Context
import android.content.ComponentCallbacks2
import androidx.test.core.app.ApplicationProvider
import dev.offlinescroll.OfflineScrollApplication
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LocalStoreUpgradeTest {
    private lateinit var context: Context
    private lateinit var store: LocalStore
    @Before fun setup() {
        context = ApplicationProvider.getApplicationContext()
        store = LocalStore(context)
        store.clear()
    }
    @Test fun oldFavoritesAndSourcesSurviveNewLikeFields() {
        context.getSharedPreferences("local_records", Context.MODE_PRIVATE).edit()
            .putStringSet("favorites", setOf("sample-a")).putStringSet("hidden", setOf("sample-b"))
            .putStringSet("sources", setOf("sample-a")).putBoolean("fill", true).commit()
        assertTrue(store.flags().getValue("sample-a").favorite)
        assertFalse(store.flags().getValue("sample-a").liked)
        assertTrue(store.flags().getValue("sample-b").hidden)
        assertEquals(setOf("sample-a"), store.sources())
        assertFalse(store.preferences().fill)
        assertFalse(store.preferences().introSeen)
    }
    @Test fun likesAndSavesAreIndependentAndPersistent() {
        store.setFlags(mapOf("sample-a" to VideoFlag(favorite = true), "sample-b" to VideoFlag(liked = true)))
        val restored = LocalStore(context).flags()
        assertTrue(restored.getValue("sample-a").favorite)
        assertFalse(restored.getValue("sample-a").liked)
        assertTrue(restored.getValue("sample-b").liked)
        assertFalse(restored.getValue("sample-b").favorite)
    }
    @Test fun welcomeIsRememberedWithoutResettingExistingSettings() {
        val values = Preferences(gallery = true, muted = false, speed = 1.5f, introSeen = true)
        store.save(values)
        assertEquals(values, LocalStore(context).preferences())
    }
    @Test fun upgradeDropsStaleMetadataButKeepsReactions() {
        val index = java.io.File(context.noBackupFilesDir, "library-index.json")
        index.writeText("old library")
        store.setFlags(mapOf("sample-a" to VideoFlag(favorite = true)))
        store.discardLegacyIndex()
        assertFalse(index.exists())
        assertTrue(store.flags().getValue("sample-a").favorite)
    }
    @Test fun clearRemovesLikesSourcesSessionAndIndex() {
        store.save(Preferences(introSeen = true))
        store.setFlags(mapOf("sample-a" to VideoFlag(favorite = true, liked = true)))
        store.setSources(setOf("sample-a"))
        store.saveSession(Session(QueueSnapshot(listOf("sample-a"), 0), 1234))
        val index = java.io.File(context.noBackupFilesDir, "library-index.json").also { it.writeText("old") }
        store.clear()
        assertTrue(store.flags().isEmpty()); assertTrue(store.sources().isEmpty())
        assertNull(store.session()); assertFalse(store.preferences().introSeen)
        assertFalse(index.exists())
    }
    @Test fun ordinaryBackgroundingDoesNotForceLowResourcePlayback() {
        val application = context as OfflineScrollApplication
        application.pressure.value = false
        application.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertFalse(application.pressure.value)
        application.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        assertTrue(application.pressure.value)
        application.pressure.value = false
    }
}
