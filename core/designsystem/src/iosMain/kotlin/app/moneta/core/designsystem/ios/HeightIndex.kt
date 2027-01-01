package app.moneta.core.designsystem.ios

import kotlin.math.abs
import kotlin.reflect.KClass

/** How much higher the rows and the spaces of a list have to be, in points. */
data class EdgeFit(val grow: Float, val spread: Float) {
    internal companion object {
        val None = EdgeFit(0f, 0f)
    }
}

/**
 * The heights of the items of a list, in points: the measured ones, and for the rest the last height seen for an item of
 * the same class, or its own estimate. Sums are kept, so a frame of scrolling costs as much at the end as at the start.
 */
internal class HeightIndex {
    private var items: List<LinkedItem> = emptyList()
    private val measured = HashMap<String, Float>()
    private val typical = HashMap<KClass<*>, Float>()

    /** `tops[i]` — the sum of the heights before the item `i`; right up to [validTo]. */
    private var tops = DoubleArray(1)
    private var validTo = 0

    var total = 0.0
        private set

    val size: Int get() = items.size

    fun height(index: Int): Float = items[index].let { measured[it.key] ?: typical[it::class] ?: it.height }

    fun setItems(items: List<LinkedItem>) {
        if (this.items === items) return
        this.items = items
        recount()
    }

    /** The text size changed: nothing measured is right any more. */
    fun forget() {
        measured.clear()
        typical.clear()
        recount()
    }

    /** Takes the real [height] of the item at [index]; `true` when it moved the items below. */
    fun measure(index: Int, height: Float): Boolean {
        val item = items.getOrNull(index) ?: return false
        val before = height(index)
        val known = measured.put(item.key, height)
        // The rows of a kind have changed together: the ones not seen yet change with them.
        val moved = known != null && known == typical[item::class] && abs(known - height) > SAME
        if (item::class !in typical || moved) {
            typical[item::class] = height
            recount()
            return true
        }
        if (abs(before - height) <= SAME) return false
        validTo = minOf(validTo, index)
        total += height - before
        return true
    }

    fun top(index: Int): Double {
        while (validTo < index) {
            tops[validTo + 1] = tops[validTo] + height(validTo)
            validTo++
        }
        return tops[index]
    }

    /** The item that stands at [y] of the content. */
    fun indexAt(y: Double): Int {
        var index = 0
        while (index < items.lastIndex && top(index + 1) <= y) index++
        return index
    }

    /**
     * How a list at its top has to be stretched for the keypad under [room] to cut no item: every item that [grows]
     * higher by [EdgeFit.grow], and when that is not enough every one that [spreads] by [EdgeFit.spread]; nothing gets
     * smaller. The edge stands between two items or anywhere in one that is [free], past the item at [last], which stays
     * over it. [grown] and [spread] — what the heights have of both already. `null` — not within [maxGrow] and
     * [maxSpread]: the list has to scroll.
     */
    fun fit(
        room: Float,
        last: Int,
        grown: Float,
        spread: Float,
        maxGrow: Float,
        maxSpread: Float,
        grows: (Int) -> Boolean,
        spreads: (Int) -> Boolean,
        free: (Int) -> Boolean,
    ): EdgeFit? {
        var bottom = 0f
        var rows = 0
        var spaces = 0
        var best: EdgeFit? = null
        for (index in items.indices) {
            val top = bottom
            var height = height(index)
            if (grows(index)) {
                height -= grown
                rows++
            }
            if (spreads(index)) {
                height -= spread
                spaces++
            }
            bottom += height
            if (index < last) continue
            if (index > last && free(index) && room >= top - EDGE && room <= bottom + EDGE) return EdgeFit.None
            val short = room - bottom
            if (short < -EDGE) return best
            val need = short.coerceAtLeast(0f)
            val grow = if (rows == 0) 0f else minOf(maxGrow, need / rows)
            val left = need - grow * rows
            val extra = when {
                left <= EDGE -> 0f
                spaces == 0 -> continue
                else -> left / spaces
            }
            val known = best
            if (extra <= maxSpread && (known == null || extra < known.spread || extra == known.spread && grow < known.grow)) {
                best = EdgeFit(grow, extra)
            }
        }
        // The list ends over the keypad: there is nothing to cut.
        return if (bottom <= room + EDGE) EdgeFit.None else best
    }

    /**
     * Where a list with [room] over the keypad stands, the nearest to [wanted], so that the keypad cuts no item (the edge
     * is between two of them or in a [free] one) and the item at [focused] is seen from its start; the item at [last] is
     * seen too when there is such a place. `null` — there is none at all.
     */
    fun rest(room: Float, focused: Int, last: Int, wanted: Float, free: (Int) -> Boolean): Float? {
        val end = (total - room).coerceAtLeast(0.0).toFloat()
        val edges = items.indices.map { top(it + 1).toFloat() - room }.filter { it > -EDGE && it < end + EDGE } + end
        val under = wanted + room
        val inside = wanted in 0f..end && items.indices.any { free(it) && under >= top(it) && under <= top(it + 1) }
        val places = if (inside) edges + wanted else edges
        val start = top(focused).toFloat()
        fun place(shown: Int): Float? {
            val least = (top(shown + 1).toFloat() - room).coerceAtLeast(0f)
            return places.filter { it >= least - EDGE && it <= start + EDGE }.minByOrNull { abs(it - wanted) }
        }
        val found = place(last) ?: place(focused) ?: return null
        return if (abs(found - wanted) <= EDGE) wanted else found.coerceIn(0f, end)
    }

    private fun recount() {
        if (tops.size < items.size + 1) tops = DoubleArray(items.size + 1)
        validTo = 0
        total = if (items.isEmpty()) 0.0 else top(items.size)
    }

    private companion object {
        const val SAME = 0.05f

        /** An edge is as near as the rounding to pixels lets it be. */
        const val EDGE = 1.5f
    }
}
