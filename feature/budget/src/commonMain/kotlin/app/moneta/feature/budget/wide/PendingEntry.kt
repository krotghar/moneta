package app.moneta.feature.budget.wide

import androidx.compose.ui.input.key.Key
import app.moneta.feature.budget.state.AllocationInput
import app.moneta.feature.budget.state.BudgetRow
import app.moneta.feature.budget.state.BudgetRowKey
import kotlinx.datetime.YearMonth

/** What was typed for a row and was not written: [row] is `null` where no row could be told. */
internal data class Unwritten(val row: BudgetRow?, val text: String, val key: BudgetRowKey? = row?.key)

/** What to do with a [PendingEntry]: the amounts to write, the field to open and what is left out. */
internal data class PendingOutcome(
    val writes: List<Pair<BudgetRow, AllocationInput>>,
    val open: BudgetRow?,
    val openText: String,
    val unwritten: List<Unwritten>,
)

/**
 * All the rules of typing while [month] is on its way, starting at the row [key] (`null` — where the month starts
 * from). The keys and clicks are kept as they came and read over the rows of the month once it is known.
 */
internal class PendingEntry(val month: YearMonth, val key: BudgetRowKey?) {
    private sealed interface Step {
        data class Press(val pressed: Key, val char: Char?, val shift: Boolean) : Step

        data class Click(val row: BudgetRowKey) : Step

        data object Undo : Step
    }

    /** A field finished with something typed in it. */
    private data class Field(val row: BudgetRowKey?, val text: String)

    private val steps = mutableListOf<Step>()

    /** A key without Ctrl or Cmd, with its character if it has one. */
    fun press(pressed: Key, char: Char?, shift: Boolean) {
        steps += Step.Press(pressed, char, shift)
    }

    /** A click on the row [clicked]: what is typed stays with its row, the typing goes on in that one. */
    fun click(clicked: BudgetRowKey) {
        steps += Step.Click(clicked)
    }

    /** Ctrl/Cmd+Z: drops the open text, or without one the text of the last finished field. */
    fun undo() {
        steps += Step.Undo
    }

    /**
     * The fields laid over the rows of the month, [rowsFor] the current row. A text that is no amount opens its field
     * and nothing after it is written; [abandoned] — the month is not going to be shown, nothing is written at all.
     */
    fun resolve(start: BudgetRowKey?, digits: Int, abandoned: Boolean, rowsFor: (BudgetRowKey?) -> List<BudgetRow>): PendingOutcome {
        val finished = mutableListOf<Field>()
        var cursor = key ?: start
        var text: String? = null

        fun close() {
            text?.let { finished += Field(cursor, it) }
            text = null
        }

        fun finish(step: Int) {
            close()
            val rows = rowsFor(cursor)
            val position = rows.indexOfFirst { it.key == cursor }
            // From a row that takes nothing there is no saying where the next amount was meant for.
            cursor = if (rows.getOrNull(position)?.editable != true) {
                null
            } else {
                generateSequence(position + step) { it + step }.takeWhile { it in rows.indices }
                    .firstOrNull { rows[it].editable }?.let { rows[it].key }
            }
        }

        steps.forEach { step ->
            when (step) {
                is Step.Press -> when (step.pressed) {
                    Key.Enter, Key.NumPadEnter, Key.Tab -> finish(if (step.shift) -1 else 1)
                    Key.DirectionDown -> finish(1)
                    Key.DirectionUp -> finish(-1)
                    Key.Backspace -> text = text.orEmpty().dropLast(1)
                    // Keys of no use here are dropped.
                    else -> if (step.char != null) text = text.orEmpty() + step.char
                }
                // A click on the row the typing stands in changes nothing: it is the same field.
                is Step.Click -> if (step.row != cursor) {
                    close()
                    cursor = step.row
                }
                Step.Undo -> if (text != null) text = null else finished.removeLastOrNull()
            }
        }

        val writes = mutableListOf<Pair<BudgetRow, AllocationInput>>()
        val unwritten = mutableListOf<Unwritten>()
        var open: BudgetRow? = null
        var openText = ""
        var stopped = false
        for (field in finished) {
            val row = rowsFor(field.row).firstOrNull { it.key == field.row }
            if (abandoned || stopped || row?.editable != true) {
                // Erased and finished is a zero meant to be written.
                unwritten += Unwritten(row, field.text.ifEmpty { "0" }, field.row)
                continue
            }
            val input = AllocationInput.parse(field.text, digits)
            if (input == null) {
                open = row
                openText = field.text
                stopped = true
            } else {
                writes += row to input
            }
        }
        val standing = rowsFor(cursor).firstOrNull { it.key == cursor }
        if (!abandoned && !stopped && standing?.editable == true) {
            open = standing
            openText = text.orEmpty()
        } else {
            text?.let { unwritten += Unwritten(standing, it, cursor) }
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
                PendingEntry(month, current).also { it.press(pressed, char, shift = false) }
            else -> null
        }
    }
}

/** «Не записано: 45,000 — Кафе, 3000 — Транспорт». */
internal fun notWrittenText(unwritten: List<Pair<String?, String>>): String =
    "Не записано: " + unwritten.joinToString(", ") { (name, text) -> if (name == null) text else "$text \u2014 $name" }
