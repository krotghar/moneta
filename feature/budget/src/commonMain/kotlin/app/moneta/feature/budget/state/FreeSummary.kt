package app.moneta.feature.budget.state

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.Figure
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.feature.budget.ui.splitFreeOperations

internal enum class FreeKind { Previous, Opening, Income, FromSavings, TransfersOut, Overspending, Allocated, SetAside, Other }

internal data class FreePart(val kind: FreeKind, val amount: Money, val lines: List<BreakdownLine>)

/** «Свободно» by what it is made of: every line of [free] is in exactly one part, so they add up to its total. */
internal fun freeSummary(free: Figure): List<FreePart> {
    val (incomes, fromSavings, transfersOut) = splitFreeOperations(free.lines)
    val kinds: Map<FreeKind, List<BreakdownLine>> = free.lines.groupBy { line ->
        when (line) {
            is BreakdownLine.PreviousFreeLine -> FreeKind.Previous
            is BreakdownLine.OpeningBalanceLine, is BreakdownLine.AccountStartBalanceLine -> FreeKind.Opening
            is BreakdownLine.OperationLine -> when (line) {
                in incomes -> FreeKind.Income
                in fromSavings -> FreeKind.FromSavings
                in transfersOut -> FreeKind.TransfersOut
                else -> FreeKind.Other
            }
            is BreakdownLine.OverspendingLine -> FreeKind.Overspending
            is BreakdownLine.AllocationLine -> FreeKind.Allocated
            is BreakdownLine.FutureAllocationsLine -> FreeKind.SetAside
            else -> FreeKind.Other
        }
    }
    return FreeKind.entries.mapNotNull { kind ->
        kinds[kind]?.let { lines -> FreePart(kind, lines.map { it.amount }.sum(free.total.currency), lines) }
    }
}
