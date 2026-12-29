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
 * a held item.
 */
@Composable
fun <T : LinkedItem> LinkedList(
    link: ScrollLink,
    items: List<T>,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    menu: (T) -> List<RowAction> = { emptyList() },
    content: LazyListScope.() -> Unit,
) {
    val density = LocalDensity.current
    val follower = remember(link, state) { ListFollower(link, state) }
    val shown = rememberUpdatedState(items)
    val actions = rememberUpdatedState(menu)
    SideEffect { follower.update(items, density) }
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
    private var density: Density = Density(1f)
    private var items: List<LinkedItem> = emptyList()
    private val known = HashMap<String, Float>()
    private var viewport = 0f
    private var total = 0f

    fun update(items: List<LinkedItem>, density: Density) {
        this.density = density
        if (this.items === items) return
        this.items = items
        count()
    }

    private fun height(index: Int): Float = items[index].let { known[it.key] ?: it.height }

    private fun count() {
        var sum = 0f
        for (index in items.indices) sum += height(index)
        if (sum == total) return
        total = sum
        link.onContentHeight(sum.toDouble())
    }

    fun measured(info: LazyListLayoutInfo) {
        viewport = info.viewportSize.height / density.density
        var changed = false
        info.visibleItemsInfo.forEach { item ->
            val height = item.size / density.density
            if (known.put(item.key as String, height) != height) changed = true
        }
        if (changed) count()
    }

    /** Where the list stands, by the heights known so far. */
    private fun position(): Float {
        var sum = 0f
        for (index in 0 until minOf(state.firstVisibleItemIndex, items.size)) sum += height(index)
        return sum + state.firstVisibleItemScrollOffset / density.density
    }

    fun max(): Float = (total + link.topInset + link.bottomInset - viewport).coerceAtLeast(0f)

    fun follow(offset: Float) {
        val wanted = offset.coerceIn(0f, max())
        val delta = wanted - position()
        if (viewport > 0f && abs(delta) > viewport * JUMP_SCREENS) {
            jump(wanted)
        } else if (abs(delta) > SETTLED) {
            state.dispatchRawDelta(delta * density.density)
        }
    }

    /** Composing everything on the way would take longer than a frame. */
    private fun jump(wanted: Float) {
        var left = wanted
        var index = 0
        while (index < items.lastIndex && left > height(index)) {
            left -= height(index)
            index++
        }
        state.requestScrollToItem(index, (left * density.density).toInt())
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
            val top = (item.offset + start) / density.density
            y >= top && y < top + item.size / density.density
        } ?: return null
        return Triple(found.index, (found.offset + start) / density.density, found.size / density.density)
    }

    private companion object {
        const val JUMP_SCREENS = 3
        const val SETTLED = 0.01f
    }
}

/** Content of a known height — a form — that stands where the native scroll view of [link] is. */
@Composable
fun LinkedColumn(link: ScrollLink, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxWidth()
                .wrapContentHeight(Alignment.Top, unbounded = true)
                .graphicsLayer { translationY = -link.offset * density.density }
                .padding(top = link.topInset.dp)
                .onSizeChanged { link.onContentHeight(it.height / density.density.toDouble()) },
        ) { content() }
    }
}
