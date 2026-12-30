package app.moneta.feature.budget.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.moneta.core.budget.BreakdownLine
import app.moneta.core.designsystem.component.BreakdownHeader
import app.moneta.core.designsystem.component.BreakdownSheet
import app.moneta.core.designsystem.component.BreakdownSum
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.ruCount
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.money.sum
import app.moneta.core.model.operation.OperationKind
import app.moneta.feature.budget.state.BudgetUiState
import kotlinx.datetime.minusMonth
import app.moneta.core.designsystem.component.BreakdownLine as BreakdownRow

/** Breakdown of «Свободно для распределения»: what came in, what was taken and what is set aside for later. */
@Composable
internal fun FreeSheet(state: BudgetUiState.Ready) {
    val free = state.free ?: return
    val main = state.mainCurrency
    val names = state.names
    val previous = state.month.minusMonth()
    val lines = free.lines
    BreakdownSheet(Modifier.verticalScroll(rememberScrollState())) {
        BreakdownHeader("Свободно для распределения · ${RuDates.nominative(state.month)}", free.total)

        lines.filterIsInstance<BreakdownLine.PreviousFreeLine>().forEach { line ->
            BreakdownRow(
                icon = "history",
                title = "Осталось с ${RuDates.genitive(line.fromMonth)}",
                amount = line.amount,
                caption = "не распределено к концу ${RuDates.genitive(line.fromMonth)}",
            )
        }

        val opening = lines.filter { it is BreakdownLine.OpeningBalanceLine || it is BreakdownLine.AccountStartBalanceLine }
        if (opening.isNotEmpty()) {
            BreakdownGroup("Начальные остатки", opening.map { it.amount }.sum(main))
            opening.forEach { line ->
                val (accountId, original, caption) = when (line) {
                    is BreakdownLine.OpeningBalanceLine ->
                        Triple(line.accountId, line.original, "на 1 ${RuDates.genitive(state.month)} · старт бюджета")
                    is BreakdownLine.AccountStartBalanceLine ->
                        Triple(line.accountId, line.original, "${RuDates.dayMonthShort(line.date)} · новый счёт")
                    else -> error("Unexpected line $line")
                }
                val foreign = if (original.currency != main) " · ${formatAmount(original, AmountSign.Auto)}" else ""
                BreakdownRow(
                    icon = "account_balance_wallet",
                    title = names.accounts[accountId] ?: "Счёт",
                    amount = line.amount,
                    caption = caption + foreign,
                )
            }
        }

        val (incomes, fromSavings, transfersOut) = splitFreeOperations(lines)
        if (incomes.isNotEmpty()) {
            BreakdownGroup("Доходы ${RuDates.genitive(state.month)}", incomes.map { it.amount }.sum(main))
            incomes.forEach { line ->
                BreakdownRow(
                    icon = when (line.kind) {
                        OperationKind.TRANSFER -> MtIcons.TRANSFER
                        OperationKind.DEBT -> MtIcons.DEBT
                        else -> "payments"
                    },
                    title = operationTitle(line, names, incoming = true),
                    amount = line.amount,
                    caption = operationCaption(line, names),
                    amountColor = MonetaTheme.extendedColors.amountIncome,
                )
            }
        }

        if (fromSavings.isNotEmpty()) {
            BreakdownGroup(FROM_SAVINGS_TITLE, fromSavings.map { it.amount }.sum(main))
            fromSavings.forEach { line ->
                BreakdownRow(
                    icon = MtIcons.TRANSFER,
                    title = operationTitle(line, names, incoming = true),
                    amount = line.amount,
                    caption = operationCaption(line, names),
                )
            }
        }

        if (transfersOut.isNotEmpty()) {
            BreakdownGroup("Переводы вне бюджета", transfersOut.map { it.amount }.sum(main))
            transfersOut.forEach { line ->
                BreakdownRow(
                    icon = MtIcons.TRANSFER,
                    title = operationTitle(line, names, incoming = false),
                    amount = line.amount,
                    caption = operationCaption(line, names),
                )
            }
        }

        val overspending = lines.filterIsInstance<BreakdownLine.OverspendingLine>()
        if (overspending.isNotEmpty()) {
            val over = MonetaTheme.extendedColors.budgetOver
            BreakdownGroup("Перерасход ${RuDates.genitive(previous)}", overspending.map { it.amount }.sum(main), over)
            overspending.forEach { line ->
                BreakdownRow(
                    icon = MtIcons.ERROR,
                    title = names.categories[line.categoryId] ?: "Конверт",
                    amount = line.amount,
                    caption = "конверт ушёл в минус в конце месяца",
                )
            }
        }

        val allocations = lines.filterIsInstance<BreakdownLine.AllocationLine>()
        val future = lines.filterIsInstance<BreakdownLine.FutureAllocationsLine>()
        if (allocations.isNotEmpty() || future.isNotEmpty()) {
            val allocated = allocations.map { it.amount }.sum(main)
            val setAside = future.map { it.amount }.sum(main)
            BreakdownGroup("Распределено вами", allocated + setAside)
            if (allocations.isNotEmpty()) {
                BreakdownRow(
                    icon = "input",
                    title = "В конверты ${RuDates.genitive(state.month)}",
                    amount = allocated,
                    caption = ruCount(allocations.size, "конверт", "конверта", "конвертов"),
                )
            }
            if (future.isNotEmpty()) {
                BreakdownRow(
                    icon = "event_upcoming",
                    title = "Отложено на будущие месяцы",
                    amount = setAside,
                    caption = future.joinToString(", ") { futureCaption(it, state) },
                )
            }
        }

        BreakdownSum("Свободно", free.total)
        InfoPlate(
            "Учитываются только счета «в бюджете». Возвраты (доход с категорией расхода) идут в конверт своей категории, а не сюда.",
            modifier = Modifier.padding(top = Spacing.space4),
        )
    }
}

private fun futureCaption(line: BreakdownLine.FutureAllocationsLine, state: BudgetUiState.Ready): String {
    val month = line.month
    val name = RuDates.nominative(month)
    return if (month.year == state.month.year) name else "$name ${month.year}"
}
