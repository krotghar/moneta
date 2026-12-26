package app.moneta.feature.budget.state

import app.moneta.core.model.money.Money
import app.moneta.feature.budget.ui.RuDates
import kotlinx.datetime.YearMonth

internal enum class QuickKind { Cover, LastAllocated, LastSpent, Usual, ReturnRest, CloseFreeMinus }

/** A one-click action on an envelope: [input] is what it types, [amount] — the figure shown next to [label]. */
internal data class QuickAmount(val kind: QuickKind, val label: String, val amount: Money, val input: AllocationInput)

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
    row.lastMonthAllocated?.let { set(QuickKind.LastAllocated, "Как в $month", it) }
    row.lastMonthSpent?.takeIf { it != row.lastMonthAllocated }?.let { set(QuickKind.LastSpent, "Потрачено в $month", it) }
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
