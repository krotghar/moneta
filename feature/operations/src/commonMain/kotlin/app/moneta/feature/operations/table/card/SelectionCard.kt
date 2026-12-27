package app.moneta.feature.operations.table.card

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import app.moneta.core.designsystem.component.LocalTouchInput
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.component.undoKeys
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.feature.operations.table.TableHost
import app.moneta.feature.operations.table.TableUiState
import app.moneta.feature.operations.table.logic.PostSkip
import app.moneta.feature.operations.table.logic.SelectionSummary
import app.moneta.feature.operations.table.postEstimate
import app.moneta.feature.operations.table.postSelected

private const val LINES = 14

/** The card of several marked rows: what they come to and what they are made of. */
@Composable
internal fun SelectionCard(summary: SelectionSummary, host: TableHost, content: TableUiState.Content) {
    val colors = MonetaTheme.colors
    val income = MonetaTheme.extendedColors.amountIncome
    val sums = content.base.refs.sums
    Column {
        MtCardHeader("Выбрано ${summary.count}", onClose = {
            host.table.clearMarks()
            host.table.focus()
        })
        CardBody {
            if (summary.flows.isNotEmpty() || summary.planned > 0) {
                CardBox {
                    summary.flows.forEach { flow ->
                        val (name, sign) = when (flow.kind) {
                            SelectionSummary.Kind.Expense -> "Расходы" to AmountSign.Minus
                            SelectionSummary.Kind.Income -> "Доходы" to AmountSign.Plus
                            SelectionSummary.Kind.Transfer -> SelectionSummary.TRANSFERS to AmountSign.None
                        }
                        val color = if (flow.kind == SelectionSummary.Kind.Income) income else colors.onSurface
                        CardLine(name, formatAmount(flow.amount, sign), colors.onSurface, color, strong = true)
                    }
                    summary.converted?.let { CardLine("Всего", it, colors.onSurfaceVariant, colors.onSurfaceVariant) }
                    if (summary.planned > 0) CardText("Плановые · ${summary.planned}", color = MonetaTheme.extendedColors.planned)
                }
            }
            if (summary.lines.isNotEmpty()) {
                CardBox {
                    summary.lines.take(LINES).forEach { line ->
                        val sign = if (line.kind == SelectionSummary.Kind.Income) AmountSign.Plus else AmountSign.None
                        CardLine(
                            "${line.name} · ${line.count}",
                            line.total?.let { sums.text(it, sign) }.orEmpty(),
                            colors.onSurface,
                            if (line.kind == SelectionSummary.Kind.Income) income else colors.onSurface,
                        )
                    }
                    if (summary.lines.size > LINES) CardText("ещё ${summary.lines.size - LINES}", color = colors.onSurfaceVariant)
                }
            }
            if (summary.planned > 0) Posting(host, content)
            CardText(
                if (LocalTouchInput.current) "Любое действие можно вернуть." else "Любое действие можно вернуть: ${undoKeys()}.",
                color = colors.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun Posting(host: TableHost, content: TableUiState.Content) {
    val (count, left) = postEstimate(content.base, host.selected())
    if (count > 0) CardButton("Провести $count", "check", host::postSelected)
    val waiting = left.values.sum()
    if (waiting > 0) {
        CardText(
            "$waiting ${ruPlural(waiting, "останется", "останутся", "останутся")}: ${PostSkip.reasons(left).joinToString(", ")}",
            color = MonetaTheme.colors.onSurfaceVariant,
            maxLines = 3,
        )
    }
}
