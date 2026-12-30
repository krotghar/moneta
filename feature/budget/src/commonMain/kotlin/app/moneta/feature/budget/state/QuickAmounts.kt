package app.moneta.feature.budget.state

import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth

internal enum class QuickKind { Cover, LastAllocated, LastSpent, Usual, ReturnRest, CloseFreeMinus }

/** A one-click action on an envelope: [input] is what it types, [amount] — the figure shown next to [label]. */
internal data class QuickAmount(val kind: QuickKind, val label: String, val amount: Money, val input: AllocationInput)

/** The sums of the month before to repeat: «как в октябре» is always what was allocated, [spent] is there only when it differs. */
internal data class LastMonth(val allocated: Money? = null, val spent: Money? = null)

internal val AllocateRow.lastMonth: LastMonth
    get() = LastMonth(lastMonthAllocated, lastMonthSpent.takeIf { it != lastMonthAllocated })

/** The same actions for the card and the menu of a row; one that would change nothing is left out. */
internal fun quickAmounts(
    row: AllocateRow,
    figures: EnvelopeEditFigures,
    usual: Money?,
    previousMonth: YearMonth,
): List<QuickAmount> = buildList {
    fun set(kind: QuickKind, label: String, amount: Money) {
        if (amount != figures.was) add(QuickAmount(kind, label, amount, AllocationInput.Set(amount.amountMinor)))
    }

    AllocateEditor.coverAmount(row)?.let {
        val children = row.role == EnvelopeRole.Pool && row.childrenUncovered != null
        val label = if (children) "Покрыть подкатегории из Свободных" else "Покрыть из Свободных"
        add(QuickAmount(QuickKind.Cover, label, it, AllocationInput.Add(it.amountMinor)))
    }
    val month = RuDates.prepositional(previousMonth)
    row.lastMonth.allocated?.let { set(QuickKind.LastAllocated, "Как в $month", it) }
    row.lastMonth.spent?.let { set(QuickKind.LastSpent, "Потрачено в $month", it) }
    usual?.takeIf { it.amountMinor > 0 }?.let { set(QuickKind.Usual, "Сколько обычно тратим", it) }
    for (chip in EnvelopeEditor.chips(figures, previousMonth, currentMinor = null)) {
        val (kind, label) = when (chip.kind) {
            EditChipKind.ReturnRest -> QuickKind.ReturnRest to "Вернуть остаток в Свободные"
            EditChipKind.CloseFreeMinus -> QuickKind.CloseFreeMinus to "Закрыть минус Свободных"
            else -> continue
        }
        val taken = figures.was - chip.value
        add(QuickAmount(kind, label, taken, AllocationInput.Add(-taken.amountMinor)))
    }
}

/** [quickAmounts] of an envelope of the shown month; nothing where no amount may be written. */
internal fun quickAmountsOf(state: BudgetUiState.Ready, categoryId: CategoryId, currentMonth: YearMonth): List<QuickAmount> {
    val free = state.free?.total
    val envelope = state.envelopes.firstOrNull { it.categoryId == categoryId }
    if (!state.canEdit || free == null || envelope == null || envelope.isHiddenArchived()) return emptyList()
    val row = rowsOf(state).firstOrNull { it.categoryId == categoryId } ?: return emptyList()
    val uncovered = state.groups.firstOrNull { it.categoryId == categoryId }?.uncoveredTotal ?: Money.zero(free.currency)
    val usual = usualSpent(state.past, currentMonth, state.mainCurrency) { it.envelopes[categoryId]?.spent }
    val figures = EnvelopeEditFigures.of(envelope, free, childrenUncovered = uncovered)
    return quickAmounts(row, figures, usual, state.month.minusMonth())
}
