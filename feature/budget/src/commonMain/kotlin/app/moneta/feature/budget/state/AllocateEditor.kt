package app.moneta.feature.budget.state

import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.groupThousands
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.feature.budget.ui.AmountExpression
import kotlinx.datetime.YearMonth

/** Result of the keypad's done key in «Распределить». */
internal sealed interface AllocateDone {
    data class Next(val id: CategoryId) : AllocateDone
    data object HideKeypad : AllocateDone
}

/** A quick amount of the row under the focus: [label] for the chip, [value] for the field. */
internal data class QuickFill(val label: String, val value: Money)

/** Input and focus rules of the allocation screen, apart from the UI. */
internal object AllocateEditor {

    /** Expression a row gets when it takes the focus; zero is the empty text, a negative sum is «0 − 5 000». */
    fun seed(allocated: Money, minorDigits: Int): String = textOf(allocated.amountMinor, minorDigits)

    /** What to write to the budget for [text]; a dangling operator is left out: «100+» is 100. */
    fun valueToSave(text: String, minorDigits: Int): Long? {
        val finished = text.trimEnd('+', '-')
        return if (finished.isEmpty()) 0L else AmountExpression(finished, minorDigits).valueMinor()
    }

    /**
     * The text to show when the budget holds another amount for the focused [row] than [text] says and nothing typed
     * is still on its way (e.g. changed on another device or screen); null when the text stays. A value typed here
     * before is never an outside change: after 1 → 12 → 1 a late snapshot may show 12 again.
     */
    fun reseed(text: String, row: AllocateRow, minorDigits: Int): String? =
        if (row.pending || row.typed || valueToSave(text, minorDigits) == row.allocated.amountMinor) null else seed(row.allocated, minorDigits)

    /** The field text for «как в прошлом месяце»: what was allocated then. */
    fun lastMonthText(row: AllocateRow): String {
        val allocated = row.lastMonthAllocated ?: return ""
        return textOf(allocated.amountMinor, CurrencyMinorUnits.of(allocated.currency))
    }

    /** The field text for «как потрачено в прошлом месяце». */
    fun lastSpentText(row: AllocateRow): String {
        val spent = row.lastMonthSpent ?: return ""
        return textOf(spent.amountMinor, CurrencyMinorUnits.of(spent.currency))
    }

    fun coverText(text: String, overspending: Money): String {
        val digits = CurrencyMinorUnits.of(overspending.currency)
        return textOf((valueToSave(text, digits) ?: 0L) + overspending.amountMinor, digits)
    }

    /**
     * One key press. While the focus is [fresh] and the field shows a saved amount, a digit or the comma replace it
     * (like select-all); «00», backspace and the operators work on the amount as usual, so «00» never wipes it to zero.
     */
    fun press(text: String, key: KeypadKey, fresh: Boolean, minorDigits: Int): String {
        val replaces = fresh && text.isNotEmpty() && (key is KeypadKey.Digit || key == KeypadKey.Comma)
        return AmountExpression(if (replaces) "" else text, minorDigits).press(key).text
    }

    /** What the keypad's done key does: moves to the row after [focused], or hides the keypad on the last row. */
    fun done(rows: List<AllocateRow>, focused: CategoryId?): AllocateDone {
        val index = rows.indexOfFirst { it.categoryId == focused }
        if (index < 0 || index == rows.lastIndex) return AllocateDone.HideKeypad
        return AllocateDone.Next(rows[index + 1].categoryId)
    }

    /** Whether [focused] is the last row, i.e. the done key hides the keypad instead of moving on. */
    fun isLast(rows: List<AllocateRow>, focused: CategoryId?): Boolean = done(rows, focused) == AllocateDone.HideKeypad

    /**
     * The row to keep the focus on after the list changed: [focused] if it is still there, otherwise the row at
     * [lastIndex] (not past the end); without a focus — [startFocus].
     */
    fun resolveFocus(rows: List<AllocateRow>, focused: CategoryId?, lastIndex: Int): CategoryId? {
        if (rows.isEmpty()) return null
        if (focused == null) return startFocus(rows)
        if (rows.any { it.categoryId == focused }) return focused
        return rows[lastIndex.coerceIn(0, rows.lastIndex)].categoryId
    }

    /**
     * Where the screen opens: the first envelope in the red; without one, the first that is not a parent's own money
     * left at zero (its subcategories are where the money goes).
     */
    fun startFocus(rows: List<AllocateRow>): CategoryId? =
        (rows.firstOrNull { it.heldOverspending != null }
            ?: rows.firstOrNull { !(it.role == EnvelopeRole.Pool && it.allocated.isZero) }
            ?: rows.firstOrNull())?.categoryId

    /**
     * «в конверте 130 000 ֏» or «перерасход 4 100 ֏»; the parent of a group tells the group total and what it covered, a subcategory —
     * what is covered or not.
     */
    fun caption(row: AllocateRow): String {
        when (row.role) {
            EnvelopeRole.Pool -> {
                val covered = row.covered?.let { formatAmount(it, AmountSign.None, wholeUnits = true) }
                val total = row.groupTotal?.let { "всего ${formatAmount(it, AmountSign.None, wholeUnits = true)}" }
                val overspending = row.overspending
                return when {
                    overspending != null -> "перерасход напрямую · ${formatAmount(overspending, AmountSign.None, wholeUnits = true)}"
                    covered != null && row.coveredChildren.size == 1 ->
                        listOfNotNull(total, "покрыл ${row.coveredChildren.single()} $covered").joinToString(" · ")
                    covered != null -> listOfNotNull(total, "покрыл перерасход $covered").joinToString(" · ")
                    total != null -> total
                    else -> "свои деньги"
                }
            }
            EnvelopeRole.Child -> {
                val uncovered = row.overspending
                val covered = row.covered
                if (uncovered != null) return "перерасход ${formatAmount(uncovered, AmountSign.None, wholeUnits = true)}"
                if (covered != null) return "покрыто родителем ${formatAmount(covered, AmountSign.None, wholeUnits = true)}"
            }
            EnvelopeRole.Plain -> Unit
        }
        val over = row.heldOverspending
        if (over != null) return "перерасход ${formatAmount(over, AmountSign.None, wholeUnits = true)}"
        return "в конверте ${formatAmount(row.held, AmountSign.None, wholeUnits = true)}"
    }

    /** Under the name of a group whose own money has no field: «всего 256 600 ֏», and the minus of that money. */
    fun groupCaption(total: Money, overspending: Money?): String = listOfNotNull(
        "всего ${formatAmount(total, AmountSign.None, wholeUnits = true)}",
        overspending?.let { "перерасход напрямую · ${formatAmount(it, AmountSign.None, wholeUnits = true)}" },
    ).joinToString(" · ")

    /** Whether the caption tells a minus and is drawn in red. */
    fun captionIsOver(row: AllocateRow): Boolean = when (row.role) {
        EnvelopeRole.Pool, EnvelopeRole.Child -> row.overspending != null || (row.role == EnvelopeRole.Child && row.covered == null && row.heldOverspending != null)
        EnvelopeRole.Plain -> row.heldOverspending != null
    }

    /** «как в октябре · 37 500» — what was allocated then. */
    fun lastMonthChip(row: AllocateRow, previousMonth: YearMonth): String? {
        val allocated = row.lastMonth.allocated ?: return null
        return "как в ${RuDates.prepositional(previousMonth)} · ${plain(allocated)}"
    }

    /** «потрачено в октябре · 14 200»; null when nothing was spent or it equals what was allocated. */
    fun lastSpentChip(row: AllocateRow, previousMonth: YearMonth): String? {
        val spent = row.lastMonth.spent ?: return null
        return "потрачено в ${RuDates.prepositional(previousMonth)} · ${plain(spent)}"
    }

    /**
     * How much to add to cover the overspending: a subcategory's uncovered remainder; the group's own envelope — what the
     * subcategories could not get plus its own minus, if any. Null when there is nothing to cover.
     */
    fun coverAmount(row: AllocateRow): Money? {
        val own = row.overspending
        val children = row.childrenUncovered
        return when {
            row.role == EnvelopeRole.Pool && children != null -> children + (own ?: Money.zero(children.currency))
            else -> own
        }
    }

    /** «покрыть перерасход · 6 300»; the exact sum, so the field zeroes «Доступно». */
    fun coverChip(row: AllocateRow): String? {
        val amount = coverAmount(row) ?: return null
        val label = if (row.role == EnvelopeRole.Pool && row.childrenUncovered != null) "покрыть перерасход подкатегорий" else "покрыть перерасход"
        return "$label · ${plain(amount)}"
    }

    /** The quick amounts of [row] as chips; covering adds to what the row has now. */
    fun quickFills(row: AllocateRow, previousMonth: YearMonth): List<QuickFill> = listOfNotNull(
        lastMonthChip(row, previousMonth)?.let { label -> row.lastMonth.allocated?.let { QuickFill(label, it) } },
        lastSpentChip(row, previousMonth)?.let { label -> row.lastMonth.spent?.let { QuickFill(label, it) } },
        coverChip(row)?.let { label -> coverAmount(row)?.let { QuickFill(label, row.allocated + it) } },
    )

    private fun textOf(amountMinor: Long, minorDigits: Int): String = when {
        amountMinor > 0 -> AmountExpression.of(amountMinor, minorDigits).text
        amountMinor == 0L -> ""
        else -> "0-" + AmountExpression.of(-amountMinor, minorDigits).text
    }

    /** Amount without the currency sign: whole units grouped by thousands, minor units only when not zero, «−» before a negative one. */
    fun plain(money: Money): String {
        if (money.amountMinor < 0) return "\u2212" + plain(-money)
        val digits = CurrencyMinorUnits.of(money.currency)
        var scale = 1L
        repeat(digits) { scale *= 10 }
        val whole = money.amountMinor / scale
        val minor = money.amountMinor % scale
        val grouped = groupThousands(whole.toString())
        return if (minor == 0L) grouped else grouped + "," + minor.toString().padStart(digits, '0')
    }
}
