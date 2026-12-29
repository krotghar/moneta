package app.moneta.core.designsystem.ios

import kotlin.math.abs
import kotlin.reflect.KClass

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
        measured[item.key] = height
        if (item::class !in typical) {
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

    private fun recount() {
        if (tops.size < items.size + 1) tops = DoubleArray(items.size + 1)
        validTo = 0
        total = if (items.isEmpty()) 0.0 else top(items.size)
    }

    private companion object {
        const val SAME = 0.05f
    }
}
