package app.moneta.core.designsystem.chart

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription

/**
 * Picking a point of a chart without a finger or a mouse: TalkBack reads [describe] of the current [index] and offers
 * «Предыдущий» / «Следующий»; with focus, the left and right arrows do the same. No [index] — the steps start from the
 * last point.
 */
internal fun Modifier.indexSelection(count: Int, index: Int?, describe: (Int) -> String, onIndex: (Int) -> Unit): Modifier {
    if (count == 0) return this
    fun step(delta: Int): Boolean {
        val target = (index ?: count) + delta
        val next = if (index == null && delta > 0) count - 1 else target
        if (next !in 0 until count || next == index) return false
        onIndex(next)
        return true
    }
    return semantics {
        index?.let { stateDescription = describe(it) }
        customActions = listOf(
            CustomAccessibilityAction("Предыдущий") { step(-1) },
            CustomAccessibilityAction("Следующий") { step(1) },
        )
    }
        .onPreviewKeyEvent { event ->
            event.type == KeyEventType.KeyDown && when (event.key) {
                Key.DirectionLeft -> step(-1)
                Key.DirectionRight -> step(1)
                else -> false
            }
        }
        .focusable()
}

/** Scrolls [scrollState] so the span [left]..[right] (content px) is inside a viewport of [viewportPx]. */
internal suspend fun ScrollState.reveal(left: Float, right: Float, viewportPx: Float) {
    when {
        left < value -> animateScrollTo(left.toInt())
        right > value + viewportPx -> animateScrollTo((right - viewportPx).toInt())
    }
}
