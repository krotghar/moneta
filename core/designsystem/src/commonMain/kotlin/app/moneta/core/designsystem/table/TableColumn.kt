package app.moneta.core.designsystem.table

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A column of [MtTable]. Keep the list in `remember` with everything [draw] depends on as keys; what changes often is
 * better read from a state inside [draw].
 */
@Immutable
class MtTableColumn<T> private constructor(
    val key: String,
    val title: String,
    val min: Dp,
    /** 0 — the column is [min] wide; otherwise its share of what is left. */
    val weight: Float,
    val end: Boolean,
    val sortable: Boolean,
    /** The cell under the mouse is framed: a click opens something. */
    val framed: ((T) -> Boolean)?,
    /** Text of the tooltip of the cell. */
    val hint: ((T) -> String?)?,
    /** How the cell is edited, once [MtTableState.edit] or a move opens it. */
    val edit: ((T) -> MtCellEdit)?,
    /** Over the field while the cell is open, as big as it: gets the latest row and the text typed so far. */
    val below: (@Composable (T, String) -> Unit)?,
    /** Whether the cell of this row can be edited: Enter, Tab and arrows go past the ones that cannot. */
    val editable: (T) -> Boolean,
    val draw: MtCellScope.(T) -> Unit,
    /** The check box of [mtCheckColumn]; `null` — an ordinary column. */
    internal val checkColor: Color?,
) {
    constructor(
        key: String,
        title: String,
        min: Dp,
        weight: Float = 0f,
        end: Boolean = false,
        sortable: Boolean = false,
        framed: ((T) -> Boolean)? = null,
        hint: ((T) -> String?)? = null,
        edit: ((T) -> MtCellEdit)? = null,
        below: (@Composable (T, String) -> Unit)? = null,
        editable: (T) -> Boolean = { true },
        draw: MtCellScope.(T) -> Unit,
    ) : this(key, title, min, weight, end, sortable, framed, hint, edit, below, editable, draw, null)

    internal companion object {
        fun <T> check(color: Color) = MtTableColumn<T>(
            "check", "", 28.dp, 0f, false, false, null, null, null, null, { true }, {}, color,
        )
    }
}

/** Check boxes marking rows: shown on the row under the mouse, and on every row once one is marked. */
fun <T> mtCheckColumn(color: Color): MtTableColumn<T> = MtTableColumn.check(color)

/** A group is as high as a row and has the same columns; it is bold and cannot be marked. */
enum class MtRowKind { Row, Group }

@Immutable
data class MtSort(val column: String, val descending: Boolean)

/** [Menu] — the right button, Ctrl+click on a Mac, a long press. */
enum class MtTableGesture { Click, DoubleClick, Menu }

/** [cell] is the clicked cell and [at] the pointer, both in window pixels. */
@Immutable
data class MtTableHit<K : Any>(
    val gesture: MtTableGesture,
    val key: K,
    val column: String,
    val cell: Rect,
    val at: Offset,
    val shift: Boolean,
    val command: Boolean,
)

/** A cell by row key and column key. */
@Immutable
data class MtCell<K : Any>(val key: K, val column: String)
