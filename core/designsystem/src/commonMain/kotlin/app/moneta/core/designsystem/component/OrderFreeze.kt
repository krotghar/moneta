package app.moneta.core.designsystem.component

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Keeps the order of a list still while a finger is on it and [holdMillis] after the last finger is lifted: [order]
 * returns the order shown when the touch began until the pause is over, then the latest one. [onUnfrozen] is called
 * when the pause is over, so the owner asks for [order] again.
 */
internal class OrderFreeze<T>(
    initial: List<T>,
    private val scope: CoroutineScope,
    private val holdMillis: Long,
    private val onUnfrozen: () -> Unit,
) {
    private var held = initial
    private var frozen = false
    private var timer: Job? = null

    /** The order to show for the [latest] one. */
    fun order(latest: List<T>): List<T> {
        if (!frozen) held = latest
        return held
    }

    /** A finger went down (the first of them): freezes and cancels the pause of an earlier touch. */
    fun press() {
        frozen = true
        timer?.cancel()
        timer = null
    }

    /** All fingers are lifted: the order thaws after the pause. */
    fun release() {
        timer?.cancel()
        timer = scope.launch {
            delay(holdMillis)
            frozen = false
            timer = null
            onUnfrozen()
        }
    }

    /** Lifts the freeze at once and cancels the pause; the owner asks for [order] itself, [onUnfrozen] is not called. */
    fun thaw() {
        frozen = false
        timer?.cancel()
        timer = null
    }
}
