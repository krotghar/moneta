package app.moneta.core.designsystem.table

/** Keys of the rows in the order shown. The index by key is built on the first lookup. */
internal class TableRows<K : Any>(
    val size: Int,
    private val keyOf: (Int) -> K,
    private val markableAt: (Int) -> Boolean = { true },
) {
    private val indices by lazy {
        HashMap<K, Int>(size).also { map -> repeat(size) { map[keyOf(it)] = it } }
    }

    fun keyAt(index: Int): K? = if (index in 0 until size) keyOf(index) else null

    fun indexOf(key: K?): Int? = key?.let { indices[it] }

    fun markable(index: Int): Boolean = index in 0 until size && markableAt(index)

    fun markableKeys(range: IntRange = 0 until size): List<K> =
        range.filter { markable(it) }.map { keyOf(it) }
}

/** The current row and the marked ones, all by key: sync and sorting change the order under the cursor. */
internal data class TableSelection<K : Any>(
    val current: K? = null,
    /** Where the current row was last seen: moving from a row that is gone starts there. */
    val currentIndex: Int = 0,
    /** The other end of a Shift range. */
    val anchor: K? = null,
    /** Marks made before the range: a range that shrinks keeps them. */
    val base: Set<K> = emptySet(),
    val marked: Set<K> = emptySet(),
) {
    /** A plain click or move: the current row changes, the marks stay. */
    fun focus(rows: TableRows<K>, key: K): TableSelection<K> {
        val index = rows.indexOf(key) ?: return this
        return copy(current = key, currentIndex = index, anchor = key, base = marked)
    }

    /** Shift: everything between the anchor and [key] joins the marks. */
    fun extend(rows: TableRows<K>, key: K): TableSelection<K> {
        val to = rows.indexOf(key) ?: return this
        val start = anchor ?: current ?: key
        val from = rows.indexOf(start) ?: to
        val range = rows.markableKeys(minOf(from, to)..maxOf(from, to))
        return copy(current = key, currentIndex = to, anchor = rows.keyAt(from), marked = base + range)
    }

    /** Ctrl/Cmd, the check box, Space. A row that cannot be marked only becomes current. */
    fun toggle(rows: TableRows<K>, key: K): TableSelection<K> {
        val index = rows.indexOf(key) ?: return this
        if (!rows.markable(index)) return focus(rows, key)
        val next = if (key in marked) marked - key else marked + key
        return TableSelection(key, index, key, next, next)
    }

    /** The context menu acts on the marks when it is opened on one of them, otherwise on its row alone. */
    fun menu(rows: TableRows<K>, key: K): TableSelection<K> =
        if (key in marked) focus(rows, key) else clearMarks().focus(rows, key)

    /** [step] rows from the current one, clamped to the list; `Int.MIN_VALUE` and `MAX_VALUE` are its ends. */
    fun move(rows: TableRows<K>, step: Int, extend: Boolean): TableSelection<K> {
        if (rows.size == 0) return this
        val found = rows.indexOf(current)
        val target = when {
            step == Int.MIN_VALUE -> 0
            step == Int.MAX_VALUE -> rows.size - 1
            found != null -> found + step
            current == null -> 0
            // The row is gone: the one that took its place is the first step down.
            step > 0 -> currentIndex + step - 1
            else -> currentIndex + step
        }.coerceIn(0, rows.size - 1)
        val key = rows.keyAt(target) ?: return this
        return if (extend) extend(rows, key) else focus(rows, key)
    }

    fun markAll(rows: TableRows<K>): TableSelection<K> {
        // Nothing to mark yet: the marks may be waiting for their rows.
        if (rows.size == 0) return this
        val all = rows.markableKeys().toSet()
        return copy(base = all, marked = all)
    }

    fun clearMarks(): TableSelection<K> = copy(base = emptySet(), marked = emptySet())

    /** Drops the marks of rows that left the list; the current key stays, it may come back. */
    fun retain(rows: TableRows<K>): TableSelection<K> = copy(
        currentIndex = rows.indexOf(current) ?: currentIndex,
        base = base.filterTo(mutableSetOf()) { rows.indexOf(it) != null },
        marked = marked.filterTo(mutableSetOf()) { rows.indexOf(it) != null },
    )
}

/** Left edge and width of a column, px. */
internal data class ColumnSlot(val x: Float, val width: Float)

internal data class ColumnSpec(val min: Float, val weight: Float, val rigid: Boolean = false)

/**
 * Every column gets its minimum, the weighted ones share what is left. In a narrower table the weighted columns give up
 * to half of their minimum first, then all but the rigid ones shrink alike. No column is hidden.
 */
internal fun columnSlots(total: Float, columns: List<ColumnSpec>, gap: Float, start: Float, end: Float): List<ColumnSlot> {
    if (columns.isEmpty()) return emptyList()
    val room = (total - start - end - gap * (columns.size - 1)).coerceAtLeast(0f)
    val widths = FloatArray(columns.size) { columns[it].min }
    val spare = room - widths.sum()
    val weights = columns.sumOf { it.weight.toDouble() }.toFloat()
    if (spare >= 0f) {
        if (weights > 0f) columns.forEachIndexed { i, c -> widths[i] += spare * c.weight / weights }
    } else {
        val soft = columns.indices.filter { columns[it].weight > 0f }
        val softMin = soft.sumOf { columns[it].min.toDouble() }.toFloat()
        val given = minOf(-spare, softMin / 2)
        if (softMin > 0f) soft.forEach { widths[it] -= given * columns[it].min / softMin }
        val flexible = columns.indices.filter { !columns[it].rigid }
        val flexibleWidth = flexible.sumOf { widths[it].toDouble() }.toFloat()
        val deficit = minOf(widths.sum() - room, flexibleWidth)
        if (deficit > 0f) flexible.forEach { widths[it] -= deficit * widths[it] / flexibleWidth }
    }
    var x = start
    return widths.map { width -> ColumnSlot(x, width).also { x += width + gap } }
}

/** The column under [x]; the gap between two is split in half. */
internal fun columnAt(slots: List<ColumnSlot>, x: Float, gap: Float): Int =
    slots.indexOfLast { x >= it.x - gap / 2 }.coerceAtLeast(0)

/** A cell that can be edited: row index and column index. */
internal data class CellPosition(val row: Int, val column: Int)

/**
 * The nearest cell that [canEdit] in the columns [editable], forwards ([step] = 1) or backwards (-1): along the row,
 * then on to the next ones. With the column of [from] alone it goes straight down or up.
 */
internal fun nextEditable(
    from: CellPosition,
    step: Int,
    rows: Int,
    editable: List<Int>,
    canEdit: (row: Int, column: Int) -> Boolean = { _, _ -> true },
): CellPosition? {
    if (editable.isEmpty()) return null
    val columns = if (step > 0) editable else editable.asReversed()
    var row = from.row
    while (row in 0 until rows) {
        val column = columns.firstOrNull { (row != from.row || (it - from.column) * step > 0) && canEdit(row, it) }
        if (column != null) return CellPosition(row, column)
        row += step
    }
    return null
}

/** A map that forgets its oldest quarter when full. */
internal class BoundedCache<K : Any, V : Any>(private val limit: Int) {
    private val map = LinkedHashMap<K, V>()

    val size: Int get() = map.size

    operator fun get(key: K): V? = map[key]

    inline fun getOrPut(key: K, create: () -> V): V = get(key) ?: create().also { put(key, it) }

    fun put(key: K, value: V) {
        if (map.size >= limit && key !in map) {
            val old = map.keys.take((limit / 4).coerceAtLeast(1))
            old.forEach { map.remove(it) }
        }
        map[key] = value
    }
}
