package app.moneta.core.designsystem.chart

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Scrub with a finger or the pressed mouse: [onMove] with the content x while the pointer is down, [onEnd] on
 * release. Without [holdToStart] the scrub starts on press and gives way when a parent scroll consumes the pointer;
 * with it (a horizontally scrollable chart) the scrub starts after a long press without moving past the touch slop
 * and then consumes the moves so the scroll stays still.
 */
internal fun Modifier.scrubGestures(
    key: Any,
    holdToStart: Boolean,
    onMove: (Float) -> Unit,
    onEnd: () -> Unit,
): Modifier = pointerInput(key, holdToStart) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var x = down.position.x
        if (holdToStart) {
            val interrupted = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                var ended = false
                while (!ended) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                    ended = change == null || !change.pressed || change.isConsumed ||
                        (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                    if (change != null) x = change.position.x
                }
            }
            if (interrupted != null) return@awaitEachGesture
        }
        onMove(x)
        try {
            while (true) {
                val change = awaitPointerEvent(if (holdToStart) PointerEventPass.Main else PointerEventPass.Final)
                    .changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                if (holdToStart) {
                    change.consume()
                } else if (change.isConsumed) {
                    break
                }
                onMove(change.position.x)
            }
        } finally {
            onEnd()
        }
    }
}

/** The mouse over the chart without a button pressed: [onMove] with the content x, [onEnd] when it leaves. A finger does not hover. */
internal fun Modifier.hoverGestures(key: Any, onMove: (Float) -> Unit, onEnd: () -> Unit): Modifier = pointerInput(key) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull()?.takeIf { it.type == PointerType.Mouse } ?: continue
            when (event.type) {
                PointerEventType.Enter, PointerEventType.Move -> if (!change.pressed) onMove(change.position.x)
                PointerEventType.Exit -> onEnd()
            }
        }
    }
}
