package dev.offlinescroll.data

import androidx.test.core.app.ApplicationProvider
import dev.offlinescroll.OfflineScrollApplication
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CatalogAndCommentsTest {
    private fun clip(index: Int) =
        Video("content://media/external/video/media/$index", "Video %04d".format(index), "Kamera", 12_000)

    @Test fun catalogPaginatesAndHidesOldPermissionScopes() {
        val app = ApplicationProvider.getApplicationContext<OfflineScrollApplication>()
        val catalog = MediaCatalog(app)
        catalog.clear()
        val all = Array(701, ::clip)
        catalog.record(all.map { it to "old" }, document = false, "all")
        assertEquals(60, catalog.library(LibraryFilter(), false, "all", false, 0).videos.size)
        assertTrue(catalog.library(LibraryFilter(), false, "all", false, 0).hasNext)
        assertEquals(41, catalog.library(LibraryFilter(), false, "all", false, 11).videos.size)
        assertEquals(emptyList<Video>(), catalog.library(LibraryFilter(), false, null, false, 0).videos)
        catalog.record(listOf(all[12] to "old", all[68] to "old"), document = false, "selected")
        assertEquals(listOf(all[12], all[68]), catalog.library(LibraryFilter(), false, "selected", false, 0).videos)
        catalog.forgetMissing(document = false, "selected")
        assertNull(catalog.cached(all[20].key, "old"))
        assertEquals(all[12], catalog.cached(all[12].key, "old"))
        catalog.close()
    }

    @Test fun shufflePicksDifferentRowsAndPreservesLibraryFilters() {
        val app = ApplicationProvider.getApplicationContext<OfflineScrollApplication>()
        val catalog = MediaCatalog(app)
        catalog.clear()
        catalog.record(List(120) { clip(it) to "" }, document = false, "visible")
        val first = catalog.next(LibraryFilter(), "visible", false, 0, emptySet(), 12)
        val second = catalog.next(LibraryFilter(), "visible", false, first.last().rank, first.map { it.video.key }.toSet(), 12)
        assertEquals(24, (first + second).map { it.video.key }.toSet().size)
        catalog.setFlags(mapOf(clip(5).key to VideoFlag(favorite = true), clip(6).key to VideoFlag(hidden = true)))
        assertEquals(listOf(clip(5)), catalog.library(LibraryFilter(favorites = true), false, "visible", false, 0).videos)
        assertEquals(listOf(clip(6)), catalog.library(LibraryFilter(), true, "visible", false, 0).videos)
        catalog.close()
    }

    @Test fun commentsPersistAndEditsAndDeletesAreScopedByVideo() {
        val app = ApplicationProvider.getApplicationContext<OfflineScrollApplication>()
        val first = "media/8#date"
        val second = "media/9#date"
        CommentStore(app).use { store ->
            store.clear()
            store.save(first, null, "İyi çekim!\nÇığ, şüphe, öğüt ve 🎥")
            store.save(second, null, "Other video")
        }
        CommentStore(app).use { store ->
            val saved = store.read(first, 10).single()
            assertEquals("İyi çekim!\nÇığ, şüphe, öğüt ve 🎥", saved.text)
            assertThrows(IllegalStateException::class.java) { store.save(second, saved.id, "Incorrect video") }
            store.remove(second, saved.id)
            assertEquals(1, store.count(first))
            assertEquals(1, store.count(second))
            store.save(first, saved.id, "Güncellendi")
            assertEquals("Güncellendi", store.read(first, 10).single().text)
            store.remove(first, saved.id)
            assertEquals(0, store.count(first))
            assertEquals(1, store.count(second))
            store.clear()
            assertEquals(0, store.count(second))
        }
    }

    @Test fun growingCatalogKeepsActiveFeedPageAndBoundsItsHistory() {
        val deck = FeedWindow()
        deck.append((0..20).map(Int::toString))
        deck.select(7)
        val old = deck.snapshot()
        val expanded = deck.append((21..80).map(Int::toString))
        assertEquals(old.anchor, expanded.anchor)
        assertEquals("7", expanded.entries[expanded.index])
        assertEquals(FeedWindow.LIMIT, expanded.entries.size)
        val trimmed = deck.select(43)
        assertEquals("43", trimmed.entries[trimmed.index])
        assertTrue(trimmed.entries.size < FeedWindow.LIMIT)
    }
}
