package app.moneta.feature.operations.table.card

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.LocalTouchInput
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.WideSize
import app.moneta.core.designsystem.component.denseHeight
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.feature.operations.feed.FeedSums
import app.moneta.feature.operations.table.ALL_TIME
import app.moneta.feature.operations.table.TableHost
import app.moneta.feature.operations.table.TableUiState
import app.moneta.feature.operations.table.logic.MonthSummary
import app.moneta.feature.operations.table.logic.TableView
import app.moneta.feature.operations.table.monthTitle
import app.moneta.feature.operations.table.operationCount

private const val TOP = 9
private const val HOW = "Категория ставится прямо в таблице: щелчком по ней или клавишей C."
private const val HOW_TOUCH = "Категория ставится прямо в таблице: коснитесь её."
private const val TOP_EXTRA_LARGE = 14

/** The card with nothing chosen: what the shown operations come to and where the money went. */
@Composable
internal fun MonthSummaryCard(content: TableUiState.Content, host: TableHost) {
    val colors = MonetaTheme.colors
    val limit = if (LocalWindowLayout.current.size == WideSize.ExtraLarge) TOP_EXTRA_LARGE else TOP
    val summary = host.model.summary.collectAsState().value ?: return
    val month = content.filter.month
    CardBody {
        Text(
            if (content.filter.allTime || month == null) ALL_TIME else monthTitle(month),
            Modifier.padding(top = 14.dp),
            style = MonetaTheme.typography.titleMedium.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
            color = colors.onSurface,
        )
        Flow(summary, content.base.refs.sums)
        val uncategorized = content.base.counters.uncategorized
        if (uncategorized > 0 && content.filter.view != TableView.Uncategorized) {
            CardBox {
                CardText("${operationCount(uncategorized)} без категории")
                CardText(if (LocalTouchInput.current) HOW_TOUCH else HOW, color = colors.onSurfaceVariant, maxLines = 3)
                CardButton("Разнести", "help") { host.showUncategorized() }
            }
        }
        if (summary.top.isNotEmpty()) Top(summary.top.take(limit), content.base.refs.sums, host)
    }
}

@Composable
private fun Flow(summary: MonthSummary, sums: FeedSums) {
    val colors = MonetaTheme.colors
    CardBox {
        summary.income?.let { CardLine("Доходы", sums.text(it, AmountSign.Plus), colors.onSurface, MonetaTheme.extendedColors.amountIncome, strong = true) }
        summary.expense?.let { CardLine("Расходы", sums.text(it, AmountSign.Minus), colors.onSurface, colors.onSurface, strong = true) }
        val difference = summary.difference
        if (difference == null) {
            CardText("Доходов и расходов нет", color = colors.onSurfaceVariant)
        } else {
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.outlineVariant))
            CardLine("Разница", sums.text(difference, AmountSign.Auto), colors.onSurface, colors.onSurface, strong = true)
        }
    }
}

@Composable
private fun Top(lines: List<MonthSummary.Line>, sums: FeedSums, host: TableHost) {
    val colors = MonetaTheme.colors
    val largest = lines.first().total.money.amountMinor.coerceAtLeast(1)
    Column {
        CardCaption("Больше всего ушло на")
        lines.forEach { line ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(MtShapes.sm)
                    .clickable(role = Role.Button) {
                        if (line.categoryId == null) host.showUncategorized() else host.setCategory(line.categoryId)
                    }
                    // The lines are higher than this for a mouse.
                    .heightIn(min = denseHeight(36.dp))
                    .padding(vertical = 6.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                CardLine(line.name, sums.text(line.total, AmountSign.None), colors.onSurface, colors.onSurface)
                CardMeter(
                    line.total.money.amountMinor.toFloat() / largest,
                    MonetaTheme.extendedColors.chartExpense,
                    Modifier.padding(top = 3.dp),
                )
            }
        }
    }
}
