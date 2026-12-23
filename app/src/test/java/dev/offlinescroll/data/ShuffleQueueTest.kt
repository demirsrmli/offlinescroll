package dev.offlinescroll.data

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class ShuffleQueueTest {
    @Test fun emptyAndSingleVideoAreStable() {
        val queue = ShuffleQueue(Random(7))
        assertTrue(queue.reset(emptyList()).entries.isEmpty())
        assertTrue(queue.select(999).entries.isEmpty())
        queue.reset(listOf("one"))
        repeat(200) { assertEquals(QueueSnapshot(listOf("one"), 0, 2), queue.select(it)) }
    }
    @Test fun everyCycleIsAPermutationWithoutBoundaryRepeat() {
        for (count in listOf(2, 3, 19, 500)) {
            val keys = List(count) { "local-$it" }
            val queue = ShuffleQueue(Random(4))
            var snapshot = queue.reset(keys)
            val played = ArrayList<String>()
            repeat(count * 12) {
                played += snapshot.entries[snapshot.index]
                snapshot = queue.select(snapshot.index + 1)
                assertTrue(snapshot.entries.size <= count * 3)
            }
            played.chunked(count).forEach { assertEquals(keys.toSet(), it.toSet()); assertEquals(count, it.size) }
            played.chunked(count).zipWithNext().forEach { assertNotEquals(it.first.last(), it.second.first()) }
        }
    }
    @Test fun backwardsPagingDoesNotReshuffle() {
        val queue = ShuffleQueue(Random(8))
        val first = queue.reset(List(20) { "$it" })
        queue.select(12)
        queue.select(4)
        val again = queue.select(12)
        assertEquals(first.entries, again.entries)
    }
    @Test fun restoreKeepsOrderAndIndex() {
        val keys = List(40) { "$it" }
        val first = ShuffleQueue(Random(3))
        first.reset(keys)
        val session = first.select(17)
        val restored = ShuffleQueue(Random(88)).restore(keys, session)
        assertEquals(session.entries, restored.entries)
        assertEquals(session.index, restored.index)
    }
    @Test fun invalidSessionsAreRepaired() {
        val queue = ShuffleQueue(Random(1))
        val keys = listOf("a", "b", "c")
        for (saved in listOf(QueueSnapshot(listOf("gone"), 0), QueueSnapshot(keys, -1),
            QueueSnapshot(listOf("a", "a", "c"), 1), QueueSnapshot(List(20) { "a" }, 0))) {
            val repaired = queue.restore(keys, saved)
            assertEquals(keys.toSet(), repaired.entries.toSet())
            assertEquals(0, repaired.index)
        }
    }
    @Test fun repeatedReconciliationDoesNotShuffle() {
        val queue = ShuffleQueue(Random(2))
        val initial = queue.reset(listOf("a", "b", "c"))
        repeat(100) { assertEquals(initial, queue.reconcile(listOf("c", "a", "b"))) }
    }
    @Test fun deletedOrHiddenEntriesDisappear() {
        val queue = ShuffleQueue(Random(2))
        queue.reset(listOf("a", "b", "c"), "a")
        val filtered = queue.reconcile(listOf("a", "c", "new"))
        assertEquals("a", filtered.entries.first())
        assertFalse("b" in filtered.entries)
        assertEquals(setOf("a", "c", "new"), filtered.entries.toSet())
    }
    @Test fun explicitShuffleCanChangeTheOrder() {
        val queue = ShuffleQueue(Random(2))
        val keys = List(30) { "$it" }
        assertNotEquals(queue.reset(keys).entries, queue.reset(keys).entries)
    }
    @Test fun largeLibraryHistoryRemainsBounded() {
        val count = 20_000
        val keys = List(count) { "video-$it" }
        val queue = ShuffleQueue(Random(4))
        var snapshot = queue.reset(keys)
        repeat(10) {
            snapshot = queue.select(snapshot.entries.lastIndex)
            assertTrue(snapshot.entries.size <= count * 3)
        }
        assertEquals(keys.toSet(), snapshot.entries.takeLast(count).toSet())
    }
}
