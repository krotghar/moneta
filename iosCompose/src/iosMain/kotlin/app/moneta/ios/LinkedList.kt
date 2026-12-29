package app.moneta.ios

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

/**
 * A lazy list that stands where the native scroll view of [link] is. [heights] are the estimated heights of the items in
 * points: the scroll view needs the full height before the items below are measured; the measured ones replace them.
 */
@Composable
fun LinkedList(
    link: ScrollLink,
    keys: List<Any>,
    heights: (Int) -> Float,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    val density = LocalDensity.current
    val follower = remember(link, state) { ListFollower(link, state) }
    follower.density = density
    follower.update(keys, heights)
    DisposableEffect(follower) {
        link.follow = follower::follow
        onDispose { link.follow = {} }
    }
    LaunchedEffect(follower) {
        snapshotFlow { state.layoutInfo }.collect { follower.measured(it) }
    }
    LazyColumn(
        modifier
            .fillMaxSize()
            // The bounce: the list has nothing to scroll there, the whole of it moves.
            .graphicsLayer { translationY = follower.bounce(link.offset) },
        state = state,
        userScrollEnabled = false,
        contentPadding = PaddingValues(top = link.topInset.dp, bottom = link.bottomInset.dp),
        content = content,
    )
}

internal class ListFollower(private val link: ScrollLink, private val state: LazyListState) {
    var density: Density = Density(1f)
    private var keys: List<Any> = emptyList()
    private var estimate: (Int) -> Float = { 0f }
    private val known = HashMap<Any, Float>()
    private var viewport = 0f
    private var reported = -1f
    private var total = 0f

    fun update(keys: List<Any>, estimate: (Int) -> Float) {
        this.estimate = estimate
        if (this.keys === keys) return
        this.keys = keys
        count()
    }

    private fun height(index: Int): Float = known[keys[index]] ?: estimate(index)

    private fun count() {
        var sum = 0f
        for (index in keys.indices) sum += height(index)
        total = sum
        if (sum != reported) {
            reported = sum
            link.onContentHeight(sum.toDouble())
        }
    }

    fun measured(info: androidx.compose.foundation.lazy.LazyListLayoutInfo) {
        viewport = info.viewportSize.height / density.density
        var changed = false
        info.visibleItemsInfo.forEach { item ->
            val height = item.size / density.density
            if (known.put(item.key, height) != height) changed = true
        }
        if (changed) count()
    }

    /** Where the list stands, by the heights known so far. */
    private fun position(): Float {
        val first = state.firstVisibleItemIndex
        var sum = 0f
        for (index in 0 until minOf(first, keys.size)) sum += height(index)
        return sum + state.firstVisibleItemScrollOffset / density.density
    }

    private fun max(): Float = (total + link.topInset + link.bottomInset - viewport).coerceAtLeast(0f)

    fun follow(offset: Float) {
        val wanted = offset.coerceIn(0f, max())
        val delta = wanted - position()
        if (kotlin.math.abs(delta) > viewport * 3 && viewport > 0f) {
            jump(wanted)
        } else if (delta != 0f) {
            state.dispatchRawDelta(delta * density.density)
        }
    }

    private fun jump(wanted: Float) {
        var left = wanted
        var index = 0
        while (index < keys.lastIndex && left > height(index)) {
            left -= height(index)
            index++
        }
        state.requestScrollToItem(index, (left * density.density).toInt())
    }

    fun bounce(offset: Float): Float {
        val over = if (offset < 0f) offset else (offset - max()).coerceAtLeast(0f)
        return -over * density.density
    }
}
