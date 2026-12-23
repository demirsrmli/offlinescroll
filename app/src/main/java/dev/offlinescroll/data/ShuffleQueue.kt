package dev.offlinescroll.data

import kotlin.random.Random

data class QueueSnapshot(val entries: List<String>, val index: Int, val anchor: Int = 0)

/** Three cycles of bounded history. Paging backwards never consumes random numbers. */
class ShuffleQueue(private val random: Random = Random.Default) {
    private var available = emptyList<String>()
    private var entries: List<String> = emptyList()
    private var index = 0
    private var anchor = 0
    private var cycles = 1

    fun snapshot() = QueueSnapshot(entries, index, anchor)

    fun reset(keys: List<String>, first: String? = null): QueueSnapshot {
        available = keys.distinct()
        val next = available.shuffled(random).toMutableList()
        if (first != null && next.remove(first)) next.add(0, first)
        entries = next.toList()
        index = 0
        cycles = 1
        anchor++
        return snapshot()
    }

    fun restore(keys: List<String>, saved: QueueSnapshot): QueueSnapshot {
        val unique = keys.distinct()
        val allowed = unique.toHashSet()
        // A malformed or outdated session is discarded without crashing.
        if (unique.isEmpty() || saved.entries.isEmpty() || saved.index !in saved.entries.indices ||
            saved.entries.size > unique.size * 3 || saved.entries.any { it !in allowed }) {
            return reset(keys)
        }
        val chunks = saved.entries.chunked(unique.size)
        if (chunks.any { it.size != unique.size || it.toSet() != unique.toSet() } ||
            (unique.size > 1 && chunks.zipWithNext().any { it.first.last() == it.second.first() })) {
            return reset(keys)
        }
        available = unique
        entries = saved.entries.toList()
        index = saved.index
        cycles = chunks.size
        anchor++
        ensureAhead()
        return snapshot()
    }

    fun reconcile(keys: List<String>): QueueSnapshot {
        val unique = keys.distinct()
        if (unique.toSet() == available.toSet()) return snapshot()
        val current = entries.getOrNull(index)
        // Explicit source/filter changes start a new cycle, keeping the focused video when possible.
        return reset(unique, current)
    }

    fun select(page: Int): QueueSnapshot {
        if (entries.isEmpty()) return snapshot()
        index = page.coerceIn(entries.indices)
        ensureAhead()
        return snapshot()
    }

    private fun ensureAhead() {
        if (available.size <= 1 || index < entries.lastIndex) return
        val next = available.shuffled(random).toMutableList()
        if (next.first() == entries.last()) {
            val swap = random.nextInt(1, next.size)
            val first = next[0]; next[0] = next[swap]; next[swap] = first
        }
        entries = entries + next
        cycles++
        if (cycles > 3) {
            entries = entries.drop(available.size)
            index -= available.size
            cycles--
            anchor++
        }
    }
}
