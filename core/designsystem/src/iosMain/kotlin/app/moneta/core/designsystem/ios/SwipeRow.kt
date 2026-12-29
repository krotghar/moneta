package app.moneta.core.designsystem.ios

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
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
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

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
    val shift = remember(key) { Animatable(0f) }
    var width by remember { mutableStateOf(0) }
    val opened = with(LocalDensity.current) { Opened.toPx() }
    val open = state.openKey == key

    fun settle(target: Float, velocity: Float = 0f) {
        scope.launch { shift.animateTo(target, spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.86f), velocity) }
    }

    LaunchedEffect(open) { if (!open && shift.value != 0f && !shift.isRunning) shift.animateTo(0f) }

    // Past the threshold the finger learns that letting go will run the action.
    val full = width > 0 && abs(shift.value) > width * FULL_SWIPE
    LaunchedEffect(full) { if (full) Haptics.impact() }

    Box(
        modifier
            .onSizeChanged { width = it.width }
            .draggable(
                rememberDraggableState { delta ->
                    val next = shift.value + delta
                    val blocked = next > 0 && leading == null || next < 0 && trailing == null
                    scope.launch { shift.snapTo(if (blocked) shift.value + delta * 0.2f else next) }
                },
                Orientation.Horizontal,
                onDragStarted = {
                    link.onHold(true)
                    state.openKey = key
                },
                onDragStopped = { velocity ->
                    link.onHold(false)
                    val side = if (shift.value > 0) leading else trailing
                    val sign = if (shift.value > 0) 1 else -1
                    when {
                        side != null && abs(shift.value) > width * FULL_SWIPE -> {
                            state.close()
                            if (side.destructive) shift.animateTo(sign * width.toFloat()) else shift.animateTo(0f)
                            side.run()
                        }
                        side != null && (abs(shift.value) > opened * 0.6f && velocity * sign > -300 || velocity * sign > 600) ->
                            settle(sign * opened, velocity)
                        else -> {
                            state.close()
                            settle(0f, velocity)
                        }
                    }
                },
            ),
    ) {
        val moved = shift.value
        if (moved > 0 && leading != null) SwipeButton(leading, moved, full, Alignment.CenterStart) { state.close(); settle(0f); leading.run() }
        if (moved < 0 && trailing != null) SwipeButton(trailing, -moved, full, Alignment.CenterEnd) { state.close(); trailing.run() }
        Box(Modifier.offset { IntOffset(shift.value.roundToInt(), 0) }) {
            // A touch of any row closes the open one instead of opening the operation.
            content { action -> { if (state.openKey != null) state.close() else action() } }
        }
    }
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
        SfSymbol(action.symbol, 18f, if (action.destructive) Color.White else colors.onTint, Modifier.padding(horizontal = if (full) 24.dp else 0.dp))
    }
}
