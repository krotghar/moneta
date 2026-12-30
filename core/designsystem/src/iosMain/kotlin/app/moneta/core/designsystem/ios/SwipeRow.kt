package app.moneta.core.designsystem.ios

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.icon.MtIcon
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One row of the list is open at a time; a scroll or a touch elsewhere closes it. */
@Stable
class SwipeState {
    var openKey by mutableStateOf<String?>(null)

    fun close() {
        openKey = null
    }
}

private val ButtonWidth = 74.dp
private val ButtonHeight = 44.dp
private val Opened = 90.dp

/** A drag past this part of the row runs the action at once, as the system lists do. */
private const val FULL_SWIPE = 0.55f

private const val REFUSED_AFTER_MILLIS = 1_500L

/**
 * A row with an action behind each side, as `swipeActions` of SwiftUI. While it moves, [link] keeps the list still.
 */
@Composable
fun SwipeRow(
    key: String,
    link: ScrollLink,
    state: SwipeState,
    leading: RowAction?,
    trailing: RowAction?,
    modifier: Modifier = Modifier,
    content: @Composable (onTap: (() -> Unit) -> () -> Unit) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val move = remember(key) { RowMove() }
    val opened = with(LocalDensity.current) { Opened.toPx() }
    val open = state.openKey == key

    fun settle(target: Float, velocity: Float = 0f) {
        move.animation?.cancel()
        move.animation = scope.launch {
            animate(move.shift, target, velocity, spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.86f)) { value, _ -> move.shift = value }
        }
    }

    /** Runs before any animation: the row may leave the list at once. Once per gesture. */
    fun fire(action: RowAction, target: Float) {
        if (move.fired) return
        move.fired = true
        state.close()
        settle(target)
        action.run()
        // The action was refused: the row is still here and comes back.
        if (target != 0f) scope.launch { delay(REFUSED_AFTER_MILLIS); settle(0f) }
    }

    LaunchedEffect(open) { if (!open && !move.fired && move.shift != 0f) settle(0f) }

    // A row that leaves the list under the finger must not leave the list held.
    DisposableEffect(move) { onDispose { if (move.held) link.onHold(false) } }

    // Past the threshold the finger learns that letting go will run the action.
    val full = move.width > 0 && abs(move.shift) > move.width * FULL_SWIPE
    LaunchedEffect(full) { if (full && move.held) Haptics.impact() }

    Box(
        modifier
            .onSizeChanged { move.width = it.width }
            .draggable(
                rememberDraggableState { delta ->
                    val next = move.shift + delta
                    val blocked = next > 0 && leading == null || next < 0 && trailing == null
                    move.shift += if (blocked) delta * 0.2f else delta
                },
                Orientation.Horizontal,
                onDragStarted = {
                    move.animation?.cancel()
                    move.fired = false
                    move.held = true
                    link.onHold(true)
                    state.openKey = key
                },
                onDragStopped = { velocity ->
                    move.held = false
                    link.onHold(false)
                    val side = if (move.shift > 0) leading else trailing
                    val sign = if (move.shift > 0) 1 else -1
                    val distance = abs(move.shift)
                    when {
                        side != null && distance > move.width * FULL_SWIPE -> fire(side, if (side.destructive) sign * move.width.toFloat() else 0f)
                        side != null && (distance > opened * 0.6f && velocity * sign > -300 || velocity * sign > 600) -> settle(sign * opened, velocity)
                        else -> {
                            state.close()
                            settle(0f, velocity)
                        }
                    }
                },
            ),
    ) {
        val moved = move.shift
        if (moved > 0 && leading != null) SwipeButton(leading, moved, full, Alignment.CenterStart) { fire(leading, 0f) }
        if (moved < 0 && trailing != null) {
            SwipeButton(trailing, -moved, full, Alignment.CenterEnd) { fire(trailing, if (trailing.destructive) -move.width.toFloat() else 0f) }
        }
        Box(Modifier.offset { IntOffset(move.shift.roundToInt(), 0) }) {
            // A touch of any row closes the open one instead of opening the operation.
            content { action -> { if (state.openKey != null) state.close() else action() } }
        }
    }
}

/** The place of a row aside. */
@Stable
private class RowMove {
    var shift by mutableFloatStateOf(0f)
    var width by mutableIntStateOf(0)
    var animation: Job? = null
    var held = false
    var fired = false
}

@Composable
private fun BoxScope.SwipeButton(action: RowAction, moved: Float, full: Boolean, side: Alignment, onClick: () -> Unit) {
    val colors = IosTheme.colors
    val density = LocalDensity.current
    val opened = with(density) { Opened.toPx() }
    val grown: Dp = with(density) { (moved - 16.dp.toPx()).coerceAtLeast(0f).toDp() }
    val scale = (moved / opened).coerceIn(0f, 1f)
    Box(
        Modifier
            .align(side)
            .padding(horizontal = 8.dp)
            .graphicsLayer {
                alpha = scale
                scaleX = 0.5f + scale / 2
                scaleY = 0.5f + scale / 2
            }
            .width(maxOf(ButtonWidth, grown))
            .height(ButtonHeight)
            .clip(RoundedCornerShape(percent = 50))
            .background(if (action.destructive) colors.destructive else colors.tint)
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            // VoiceOver has the same action on the row itself.
            .clearAndSetSemantics {},
        contentAlignment = if (full) (if (side == Alignment.CenterStart) Alignment.CenterEnd else Alignment.CenterStart) else Alignment.Center,
    ) {
        MtIcon(action.symbol, Modifier.padding(horizontal = if (full) 24.dp else 0.dp), size = 24.dp, tint = if (action.destructive) Color.White else colors.onTint)
    }
}
