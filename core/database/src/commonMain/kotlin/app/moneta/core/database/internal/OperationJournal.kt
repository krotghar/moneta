package app.moneta.core.database.internal

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Ids of the operations written since a reader last looked, or «unknown» when a write does not name its rows.
 * An id is marked before its row is written and says only «read it again», so a rolled back write needs no cleaning up.
 * Marks of an unfinished writer are given out again until it [end]s: a reader may have come before the commit.
 */
internal class OperationJournal {
    private val state = MutableStateFlow(State(0, 0, null, emptyMap()))

    val stamp: Long get() = state.value.stamp

    /** [id] `null` — the written rows are unknown. */
    fun mark(id: String?) = state.update {
        val next = it.stamp + 1
        if (id == null || next - it.knownSince > MAX_MARKS) {
            State(next, next, null, it.writers)
        } else {
            State(next, it.knownSince, Mark(id, next, it.last), it.writers)
        }
    }

    fun begin(writer: Any) = state.update { State(it.stamp, it.knownSince, it.last, it.writers + (writer to it.stamp)) }

    fun end(writer: Any) = state.update { State(it.stamp, it.knownSince, it.last, it.writers - writer) }

    /** What was written after [cursor]; `null` — the reader has read nothing yet. */
    fun since(cursor: Long?): Changes {
        val now = state.value
        val ids = if (cursor == null || cursor < now.knownSince) {
            null
        } else {
            generateSequence(now.last) { it.previous }.takeWhile { it.stamp > cursor }.mapTo(mutableSetOf()) { it.id }
        }
        return Changes(ids, now.stamp, now.writers.values.minOrNull() ?: now.stamp)
    }

    /** [ids] `null` — everything has to be read; [cursor] is for the next [since], [stamp] tells whether a write came meanwhile. */
    class Changes(val ids: Set<String>?, val stamp: Long, val cursor: Long)

    private class Mark(val id: String, val stamp: Long, val previous: Mark?)

    private class State(val stamp: Long, val knownSince: Long, val last: Mark?, val writers: Map<Any, Long>)

    private companion object {
        const val MAX_MARKS = 4_000
    }
}
