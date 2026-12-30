package app.moneta.feature.budget.wide

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.moneta.core.budget.BreakdownLine
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.money.Money
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.FreeKind
import app.moneta.feature.budget.state.FreePart
import app.moneta.feature.budget.state.freeSummary
import app.moneta.feature.budget.ui.FROM_SAVINGS_TITLE
import app.moneta.feature.budget.ui.operationCaption
import app.moneta.feature.budget.ui.operationTitle
import kotlinx.datetime.minusMonth

private val EXPANDABLE = setOf(FreeKind.Opening, FreeKind.Income, FreeKind.FromSavings, FreeKind.TransfersOut, FreeKind.Overspending, FreeKind.Other)

/** What «Свободно» is made of. [onClose] is `null` where the card is shown because nothing is chosen. */
@Composable
internal fun FreeCard(state: BudgetUiState.Ready, onClose: (() -> Unit)?) {
    val free = state.free ?: return
    var open by remember(state.month) { mutableStateOf(emptySet<FreeKind>()) }
    val month = RuDates.nominative(state.month)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        if (onClose != null) {
            MtCardHeader("Свободно", onClose, subtitle = "для распределения · $month")
        } else {
            Column(Modifier.padding(start = CardSide, end = CardSide, top = 12.dp, bottom = 8.dp)) {
                Text("Свободно", style = MonetaTheme.typography.titleMedium, color = MonetaTheme.colors.onSurface)
                Text(
                    "для распределения · $month",
                    style = MonetaTheme.typography.bodySmall,
                    color = MonetaTheme.colors.onSurfaceVariant,
                )
            }
        }
        CardAmount(free.total)
        CardBox {
            freeSummary(free).forEach { part ->
                val expandable = part.kind in EXPANDABLE
                CardLine(
                    partTitle(state, part) + if (expandable) (if (part.kind in open) " ▴" else " ▾") else "",
                    signed(part.amount),
                    color = if (part.kind == FreeKind.Overspending) {
                        MonetaTheme.extendedColors.budgetOver
                    } else {
                        Color.Unspecified
                    },
                    onClick = if (expandable) ({ open = if (part.kind in open) open - part.kind else open + part.kind }) else null,
                )
                if (part.kind in open) {
                    Column(Modifier.padding(start = 10.dp)) { part.lines.forEach { LineOfPart(state, it) } }
                }
            }
            HorizontalDivider(Modifier.fillMaxWidth().padding(vertical = 3.dp), color = MonetaTheme.colors.outlineVariant)
            CardLine("Свободно", AllocateEditor.plain(free.total), total = true)
        }
        CardNote("Щёлкните по конверту, чтобы увидеть, из чего сложился остаток. Суммы правятся прямо в таблице: 45000, +5000 или 30000/2.")
    }
}

private fun signed(amount: Money): String = (if (amount.amountMinor > 0) "+" else "") + AllocateEditor.plain(amount)

private fun partTitle(state: BudgetUiState.Ready, part: FreePart): String {
    val previous = state.month.minusMonth()
    return when (part.kind) {
        FreeKind.Previous -> "Осталось с ${RuDates.genitive(previous)}"
        FreeKind.Opening -> "Начальные остатки"
        FreeKind.Income -> "Доходы ${RuDates.genitive(state.month)}"
        FreeKind.FromSavings -> FROM_SAVINGS_TITLE
        FreeKind.TransfersOut -> "Переводы вне бюджета"
        FreeKind.Overspending -> "Перерасход ${RuDates.genitive(previous)}"
        FreeKind.Allocated -> "Распределено"
        FreeKind.SetAside -> "Отложено на будущее"
        FreeKind.Other -> "Прочее"
    }
}

@Composable
private fun LineOfPart(state: BudgetUiState.Ready, line: BreakdownLine) {
    val names = state.names
    when (line) {
        is BreakdownLine.OperationLine -> CardLine(
            operationTitle(line, names, incoming = line.amount.amountMinor >= 0),
            signed(line.amount),
            caption = operationCaption(line, names),
        )
        is BreakdownLine.OpeningBalanceLine -> CardLine(names.accounts[line.accountId] ?: "Счёт", signed(line.amount))
        is BreakdownLine.AccountStartBalanceLine ->
            CardLine(names.accounts[line.accountId] ?: "Счёт", signed(line.amount), caption = "${RuDates.dayMonthShort(line.date)} · новый счёт")
        is BreakdownLine.OverspendingLine -> CardLine(names.categories[line.categoryId] ?: "Конверт", signed(line.amount))
        else -> CardLine("Строка бюджета", signed(line.amount))
    }
}
