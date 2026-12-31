package app.moneta.core.designsystem.ios

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** An item of [LinkedList]: [height] is an estimate in points, used until the item is measured. */
@androidx.compose.runtime.Immutable
interface LinkedItem {
    val key: String
    val height: Float
}

/**
 * A lazy list that stands where the native scroll view of [link] is. The scroll view needs the full height before the
 * items below are measured, so it starts from the estimates; the measured heights replace them. [menu] — the actions of
 * a held item, [anchor] — the key of the item [ScrollLink.stand] puts at the top.
 */
@Composable
fun <T : LinkedItem> LinkedList(
    link: ScrollLink,
    items: List<T>,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    menu: (T) -> List<RowAction> = { emptyList() },
    anchor: String? = null,
    content: LazyListScope.() -> Unit,
) {
    val density = LocalDensity.current
    val follower = remember(link, state) { ListFollower(link, state) }
    val shown = rememberUpdatedState(items)
    val actions = rememberUpdatedState(menu)
    val type = IosTheme.type
    SideEffect { follower.update(items, density, type, anchor) }
    DisposableEffect(follower) {
        link.follow = follower::follow
        link.menu = { y -> follower.itemAt(y)?.let { (index, top, height) -> shown.value.getOrNull(index)?.let { rowMenu(actions.value(it), top, height) } } }
        onDispose {
            link.follow = {}
            link.menu = { null }
        }
    }
    LaunchedEffect(follower) {
        snapshotFlow { state.layoutInfo }.collect(follower::measured)
    }
    LazyColumn(
        modifier
            .fillMaxSize()
            // The list does not scroll itself, so it has to say to VoiceOver that it can be scrolled, and how.
            .semantics {
                verticalScrollAxisRange = ScrollAxisRange({ link.offset * density.density }, { follower.max() * density.density })
                scrollBy { _, y ->
                    link.onScrollRequest((link.offset + y / density.density).coerceIn(0f, follower.max()).toDouble(), true)
                    true
                }
            }
            // The bounce: the list has nothing to scroll there, the whole of it moves.
            .graphicsLayer { translationY = follower.bounce(link.offset) },
        state = state,
        userScrollEnabled = false,
        contentPadding = PaddingValues(top = link.topInset.dp, bottom = link.bottomInset.dp),
        content = content,
    )
}

private fun rowMenu(actions: List<RowAction>, top: Float, height: Float): RowMenu? =
    if (actions.isEmpty()) null else RowMenu(actions, top.toDouble(), height.toDouble())

private class ListFollower(private val link: ScrollLink, private val state: LazyListState) {
    private val heights = link.heights
    private var density: Density = Density(1f)
    private var type: IosType? = null
    private var viewport = 0f
    private var anchorIndex = 0

    /** Until the first layout the list stands wherever it was restored: the native offset is right. */
    private var placed = false

    fun update(items: List<LinkedItem>, density: Density, type: IosType, anchor: String?) {
        this.density = density
        if (this.type != null && this.type !== type) heights.forget()
        this.type = type
        heights.setItems(items)
        anchorIndex = if (anchor == null) 0 else items.indexOfFirst { it.key == anchor }.coerceAtLeast(0)
        // Past the anchor by what the shrunk title has given up.
        val past = if (anchorIndex == 0) 0f else (link.offset - link.anchorTop.toFloat()).coerceAtLeast(0f)
        resized()
        if (link.standing && placed) return state.requestScrollToItem(anchorIndex, (past * density.density).toInt())
        // The list holds on to the row it showed first; at the very top a new row must come into view instead.
        if (link.offset <= TOP && placed) state.requestScrollToItem(0)
    }

    private fun resized() {
        link.contentHeight = heights.total
        link.anchorTop = heights.top(anchorIndex)
    }

    fun measured(info: LazyListLayoutInfo) {
        viewport = info.viewportSize.height / density.density
        // The layout may still be of the previous items.
        if (info.visibleItemsInfo.isEmpty() || info.totalItemsCount != heights.size) return
        var changed = false
        info.visibleItemsInfo.forEach { item -> changed = heights.measure(item.index, item.size / density.density) || changed }
        if (changed) resized()
        if (!placed) {
            placed = true
            follow(link.offset)
        } else if (link.standing) {
            if (abs(position() - link.offset.coerceIn(0f, max())) > DRIFT) link.onStand()
        } else if (link.offset > TOP && link.offset < max()) {
            val drift = position() - link.offset
            if (abs(drift) > DRIFT) link.onAdjust(position().toDouble())
        }
    }

    /** Where the list stands, by the heights known so far. */
    private fun position(): Float =
        (heights.top(minOf(state.firstVisibleItemIndex, heights.size)) + state.firstVisibleItemScrollOffset / density.density).toFloat()

    fun max(): Float = (heights.total + link.topInset + link.bottomInset - viewport).coerceAtLeast(0.0).toFloat()

    fun follow(offset: Float) {
        if (viewport <= 0f || heights.size == 0) return
        val wanted = offset.coerceIn(0f, max())
        val delta = wanted - position()
        if (abs(delta) > viewport * JUMP_SCREENS) {
            // Composing everything on the way would take longer than a frame.
            val index = heights.indexAt(wanted.toDouble())
            state.requestScrollToItem(index, ((wanted - heights.top(index)) * density.density).toInt())
        } else if (abs(delta) > SETTLED) {
            state.dispatchRawDelta(delta * density.density)
        }
    }

    fun bounce(offset: Float): Float {
        val over = if (offset < 0f) offset else (offset - max()).coerceAtLeast(0f)
        return -over * density.density
    }

    /** The index, the top and the height of the item at [y] of the screen. */
    fun itemAt(y: Float): Triple<Int, Float, Float>? {
        val info = state.layoutInfo
        val start = info.beforeContentPadding
        val found = info.visibleItemsInfo.firstOrNull { item ->
            val top = (item.offset + start + bounce(link.offset)) / density.density
            y >= top && y < top + item.size / density.density
        } ?: return null
        return Triple(found.index, (found.offset + start + bounce(link.offset)) / density.density, found.size / density.density)
    }

    private companion object {
        const val JUMP_SCREENS = 3
        const val SETTLED = 0.01f
        const val TOP = 0.5f

        /** A pixel of rounding is not a drift. */
        const val DRIFT = 1f
    }
}

/** Content of a known height — a form — that stands where the native scroll view of [link] is. */
@Composable
fun LinkedColumn(link: ScrollLink, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    Box(modifier.fillMaxSize().onSizeChanged { link.screenHeight = it.height / density.density }) {
        Box(
            Modifier
                .fillMaxWidth()
                .wrapContentHeight(Alignment.Top, unbounded = true)
                .graphicsLayer { translationY = -link.offset * density.density }
                .padding(top = link.topInset.dp)
                .onSizeChanged { link.contentHeight = it.height / density.density.toDouble() },
        ) { content() }
    }
}
