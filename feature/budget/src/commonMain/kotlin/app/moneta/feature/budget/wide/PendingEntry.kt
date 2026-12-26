package app.moneta.feature.budget.wide

import app.moneta.feature.budget.state.BudgetRowKey
import kotlinx.datetime.YearMonth

/**
 * What was typed while [month] was on its way, starting at the row [key] (`null` — where the month starts from): the
 * fields finished with Enter or Tab and the one still open.
 */
internal class PendingEntry(val month: YearMonth, val key: BudgetRowKey?) {
    /** [text] is `null` for a field left as it opened; [step] — the way the finishing key goes. */
    data class Entry(val text: String?, val step: Int)

    val entries = mutableListOf<Entry>()

    var text: String? = null
        private set

    fun type(char: Char) {
        text = text.orEmpty() + char
    }

    fun backspace() {
        text = text.orEmpty().dropLast(1)
    }

    fun finish(step: Int) {
        entries += Entry(text, step)
        text = null
    }
}
