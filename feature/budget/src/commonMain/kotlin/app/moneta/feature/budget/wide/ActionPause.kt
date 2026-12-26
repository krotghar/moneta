package app.moneta.feature.budget.wide

import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private val PAUSE = 500.milliseconds

/**
 * One money action at a time: the second click of a double one must not land on what has taken the place of the first
 * in the card, nor add the same amount again.
 */
internal class ActionPause(private val time: TimeSource) {
    private var last: TimeMark? = null

    /** Whether an action may go now; if so, the pause starts anew. */
    fun take(): Boolean {
        val since = last?.elapsedNow()
        if (since != null && since < PAUSE) return false
        last = time.markNow()
        return true
    }
}
