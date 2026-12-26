package app.moneta.feature.budget.wide

import androidx.compose.ui.input.key.Key
import app.moneta.feature.budget.state.AllocationInput
import app.moneta.feature.budget.state.BudgetRow
import app.moneta.feature.budget.state.BudgetRowKey
import kotlinx.datetime.YearMonth

/** What was typed for a row and was not written: [row] is `null` where no row could be told. */
internal data class Unwritten(val row: BudgetRow?, val text: String)

/** What to do with a [PendingEntry]: the amounts to write, the field to open and what is left out. */
internal data class PendingOutcome(
    val writes: List<Pair<BudgetRow, AllocationInput>>,
    val open: BudgetRow?,
    val openText: String,
    val unwritten: List<Unwritten>,
)

/**
 * All the rules of typing while [month] is on its way, starting at the row [key] (`null` — where the month starts
 * from). The keys are kept as the fields they would have been: finished ones and the open one.
 */
internal class PendingEntry(val month: YearMonth, val key: BudgetRowKey?) {
    /**
     * A field: [row] — set by a click, `null` — where the field before led; [text] — `null` while nothing is typed;
     * [step] — the way it was finished to, 0 for a click.
     */
    private data class Field(val row: BudgetRowKey?, val text: String?, val step: Int)

    private val finished = mutableListOf<Field>()
    private var row: BudgetRowKey? = null
    private var text: String? = null

    /** A key without Ctrl or Cmd, with its character if it has one. Keys of no use here are dropped. */
    fun press(pressed: Key, char: Char?, shift: Boolean) {
        when (pressed) {
            Key.Enter, Key.NumPadEnter, Key.Tab -> finish(if (shift) -1 else 1)
            Key.DirectionDown -> finish(1)
            Key.DirectionUp -> finish(-1)
            Key.Backspace -> text = text.orEmpty().dropLast(1)
            else -> if (char != null) text = text.orEmpty() + char
        }
    }

    /** A click on the row [clicked]: what is typed stays with its row, the typing goes on in that one. */
    fun click(clicked: BudgetRowKey) {
        if (clicked == row || (finished.isEmpty() && row == null && clicked == key)) return
        finish(0)
        row = clicked
    }

    /** Ctrl/Cmd+Z: drops the open text, or without one the text of the last finished field. */
    fun undo() {
        if (text != null) {
            text = null
            return
        }
        val last = finished.indexOfLast { it.text != null }
        if (last >= 0) finished[last] = finished[last].copy(text = null)
    }

    private fun finish(step: Int) {
        if (text != null || step != 0) finished += Field(row, text, step)
        row = null
        text = null
    }

    /**
     * The fields laid over the rows of the month, [rowsFor] the current row. A text that is no amount opens its field
     * and nothing after it is written; [abandoned] — the month is not going to be shown, nothing is written at all.
     */
    fun resolve(start: BudgetRowKey?, digits: Int, abandoned: Boolean, rowsFor: (BudgetRowKey?) -> List<BudgetRow>): PendingOutcome {
        val writes = mutableListOf<Pair<BudgetRow, AllocationInput>>()
        val unwritten = mutableListOf<Unwritten>()
        var cursor = key ?: start
        var open: BudgetRow? = null
        var openText = ""
        var stopped = false
        val fields = finished + Field(row, text, 0)
        fields.forEachIndexed { index, field ->
            if (field.row != null) cursor = field.row
            val rows = rowsFor(cursor)
            val position = rows.indexOfFirst { it.key == cursor }
            val target = rows.getOrNull(position)?.takeIf { it.editable }
            val last = index == fields.lastIndex
            val typed = field.text
            when {
                abandoned || stopped || target == null -> if (typed != null) unwritten += Unwritten(rows.getOrNull(position), typed)
                last -> {
                    open = target
                    openText = typed.orEmpty()
                }
                typed != null -> {
                    val input = AllocationInput.parse(typed, digits)
                    if (input == null) {
                        open = target
                        openText = typed
                        stopped = true
                    } else {
                        writes += target to input
                    }
                }
            }
            if (field.step != 0) {
                // From a row that takes nothing there is no saying where the next amount was meant for.
                cursor = if (target == null) {
                    null
                } else {
                    generateSequence(position + field.step) { it + field.step }.takeWhile { it in rows.indices }
                        .firstOrNull { rows[it].editable }?.let { rows[it].key }
                }
            }
        }
        return PendingOutcome(writes, open, openText, unwritten)
    }

    companion object {
        /**
         * What the key that begins the typing makes, the table standing on [current]: Enter and F2 open a field, a digit
         * or a sign types into one. `null` — the key is not typing.
         */
        fun start(month: YearMonth, current: BudgetRowKey?, pressed: Key, char: Char?): PendingEntry? = when {
            pressed == Key.Enter || pressed == Key.NumPadEnter || pressed == Key.F2 ->
                if (current == null || current is BudgetRowKey.Envelope) PendingEntry(month, current) else null
            char != null && char in AMOUNT_STARTS && current is BudgetRowKey.Envelope ->
                PendingEntry(month, current).also { it.text = char.toString() }
            else -> null
        }
    }
}

/** «Не записано: 45,000 — Кафе, 3000 — Транспорт». */
internal fun notWrittenText(unwritten: List<Pair<String?, String>>): String =
    "Не записано: " + unwritten.joinToString(", ") { (name, text) -> if (name == null) text else "$text \u2014 $name" }
