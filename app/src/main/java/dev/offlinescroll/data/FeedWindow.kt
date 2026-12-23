package dev.offlinescroll.data

/** Holds the active pager window. Catalog growth only adds pages after the existing ones. */
internal class FeedWindow {
    private var state = QueueSnapshot(emptyList(), 0)

    fun snapshot() = state

    fun reset(keys: List<String> = emptyList(), selected: Int = 0): QueueSnapshot {
        state = QueueSnapshot(keys, selected.coerceIn(0, (keys.size - 1).coerceAtLeast(0)), state.anchor + 1)
        return state
    }

    fun append(keys: List<String>): QueueSnapshot {
        state = state.copy(entries = state.entries + keys.take((LIMIT - state.entries.size).coerceAtLeast(0)))
        return state
    }

    fun select(index: Int): QueueSnapshot {
        val next = index.coerceIn(0, (state.entries.size - 1).coerceAtLeast(0))
        val trim = if (next >= 36) next - 18 else 0
        state = if (trim == 0) state.copy(index = next)
        else QueueSnapshot(state.entries.drop(trim), next - trim, state.anchor + 1)
        return state
    }

    fun retain(keys: Set<String>): QueueSnapshot {
        val entries = state.entries.filter { it in keys }
        if (entries == state.entries) return state
        val before = state.entries.take(state.index).count { it in keys }
        return reset(entries, before)
    }

    companion object {
        const val LIMIT = 64
    }
}
