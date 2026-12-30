package app.moneta.core.designsystem.ios

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop

/** Not zero: VoiceOver would lose the row. */
private const val UNSEEN = 0.002f
private const val REST_MILLIS = 200L

/** More than this at the bottom is the system keyboard, less — the home indicator. */
private const val KEYBOARD_FROM = 60f

internal class WholeParts(val link: ScrollLink) {
    /** The height of what is seen, in pixels. */
    var height by mutableFloatStateOf(0f)
    var content: LayoutCoordinates? = null
}

private val LocalWholeParts = staticCompositionLocalOf<WholeParts?> { null }

/** [LinkedColumn] over a keypad: while it rests, its [wholeAtRest] parts are not cut by the edge of the keypad. */
@Composable
fun LinkedWholeColumn(link: ScrollLink, content: @Composable () -> Unit) {
    val parts = remember(link) { WholeParts(link) }
    LaunchedEffect(link) {
        snapshotFlow { link.offset }.drop(1).collectLatest {
            link.resting = false
            delay(REST_MILLIS)
            link.resting = true
        }
    }
    CompositionLocalProvider(LocalWholeParts provides parts) {
        Box(Modifier.fillMaxSize().onSizeChanged { parts.height = it.height.toFloat() }) {
            LinkedColumn(link) { Box(Modifier.onGloballyPositioned { parts.content = it }) { content() } }
        }
    }
}

/** A row that the lower edge would cut is not shown until the content moves. Does nothing outside of [LinkedWholeColumn]. */
fun Modifier.wholeAtRest(): Modifier = composed {
    val parts = LocalWholeParts.current ?: return@composed this
    val density = LocalDensity.current.density
    var top by remember { mutableFloatStateOf(0f) }
    var size by remember { mutableFloatStateOf(0f) }
    var measured by remember { mutableStateOf(false) }
    val link = parts.link
    val keyboard = link.bottomInset.takeIf { it > KEYBOARD_FROM } ?: 0f
    val edge = parts.height + (link.offset - keyboard) * density
    val start = top + link.topInset * density
    val cut = measured && link.resting && start < edge && start + size > edge + 1f && size < parts.height / 2
    val alpha by animateFloatAsState(if (cut) UNSEEN else 1f)
    onGloballyPositioned { place ->
        val content = parts.content?.takeIf { it.isAttached } ?: return@onGloballyPositioned
        top = content.localPositionOf(place, Offset.Zero).y
        size = place.size.height.toFloat()
        measured = true
    }.graphicsLayer { this.alpha = alpha }
}
