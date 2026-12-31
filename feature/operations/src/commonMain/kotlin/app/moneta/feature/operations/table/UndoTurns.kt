package app.moneta.feature.operations.table

import app.moneta.core.designsystem.undo.UndoHistory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The order of the writes of the table and of Ctrl/Cmd+Z. A write makes its undo step only when it is over, so the
 * combination pressed right after it waits for its turn: otherwise it would take back the edit before. Call from the
 * main thread.
 */
internal class UndoTurns(private val history: UndoHistory, private val scope: CoroutineScope) {
    private val turn = Mutex()

    /** Apart from [turn]: a step is run from a turn, and from the message of the history without one. */
    private val database = Mutex()

    private var waiting = 0
    private var writes = 0
    private var recorded = 0

    /** Counted at once, before the coroutine gets to run: the next key may come in the same frame. */
    fun launchWrite(block: suspend () -> Unit): Job {
        waiting++
        writes++
        return scope.launch { turn.withLock { database.withLock { block() } } }.also { job ->
            job.invokeOnCompletion {
                waiting--
                writes--
            }
        }
    }

    suspend fun <T> write(block: suspend () -> T): T {
        waiting++
        writes++
        try {
            return turn.withLock { database.withLock { block() } }
        } finally {
            waiting--
            writes--
        }
    }

    /** Call from a write, after it is done. */
    fun record(text: String, undone: String? = null, onPhone: Boolean = false, takeBack: suspend () -> Unit) {
        recorded++
        history.record(text, undone, onPhone) { database.withLock { takeBack() } }
    }

    /**
     * `false` — nothing is under way, and Ctrl/Cmd+Z is the shell's. If none of the writes waited for has made a step (all
     * refused or changed nothing), nothing is taken back: the edit before them is not what the user meant.
     */
    fun undoAfterWrites(): Boolean {
        if (waiting == 0) return false
        val awaited = writes > 0
        val before = recorded
        waiting++
        scope.launch { turn.withLock { if (!awaited || recorded != before) history.undoLast() } }.invokeOnCompletion { waiting-- }
        return true
    }
}
