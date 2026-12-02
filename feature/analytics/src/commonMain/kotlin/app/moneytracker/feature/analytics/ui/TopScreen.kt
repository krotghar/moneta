package app.moneytracker.feature.analytics.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.FlowType
import app.moneytracker.core.analytics.report.TopKind
import app.moneytracker.core.analytics.report.TopOperation
import app.moneytracker.core.analytics.report.TopReport
import app.moneytracker.core.analytics.report.top
import app.moneytracker.core.designsystem.component.CategoryAvatar
import app.moneytracker.core.designsystem.component.MtSegmentedButton
import app.moneytracker.core.designsystem.component.SwitchRow
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.ruPlural
import app.moneytracker.core.designsystem.icon.MtIcons
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.navigation.OperationEditorRoute
import app.moneytracker.feature.analytics.navigation.ReportNav
import app.moneytracker.feature.analytics.navigation.reportViewModel
import app.moneytracker.feature.analytics.state.AnalyticsRefs
import app.moneytracker.feature.analytics.state.ReportData
import app.moneytracker.feature.analytics.state.RuMonths

private const val TOP_LIMIT = 10

internal data class TopParams(val kind: TopKind = TopKind.EXPENSES, val excludeRecurring: Boolean = false)

@Composable
internal fun TopScreen(nav: ReportNav) {
    val viewModel = reportViewModel("top", TopParams()) { book, period, params ->
        book.top(period, params.kind, params.excludeRecurring, TOP_LIMIT)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val params by viewModel.params.collectAsStateWithLifecycle()
    ReportScaffold(
        title = "Крупнейшие операции",
        state = state,
        onBack = nav.back,
        onPeriodChange = viewModel::setPeriod,
        belowPeriod = {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MtSegmentedButton(
                    options = listOf("Расходы", "Доходы"),
                    selectedIndex = params.kind.ordinal,
                    onSelect = { index -> viewModel.updateParams { it.copy(kind = TopKind.entries[index]) } },
                    showCheck = false,
                )
                SwitchRow(
                    title = "Без регулярных",
                    subtitle = "скрыть аренду, подписки и другие правила",
                    checked = params.excludeRecurring,
                    onCheckedChange = { checked -> viewModel.updateParams { it.copy(excludeRecurring = checked) } },
                )
            }
        },
    ) { data ->
        val report = data.report
        if (report.rows.isEmpty()) {
            item(key = "empty") {
                val incomes = params.kind == TopKind.INCOMES
                CenteredNote(
                    icon = "format_list_numbered",
                    title = if (incomes) "Доходов за период нет" else "Расходов за период нет",
                    text = if (params.excludeRecurring) "Без регулярных операций список пуст." else "Здесь появятся самые крупные операции периода.",
                )
            }
            return@ReportScaffold
        }
        item(key = "summary") {
            NumberText(
                topSummary(report, params, data.period),
                modifier = Modifier.padding(bottom = 4.dp),
                style = MoneyTrackerTheme.typography.bodySmall,
                color = MoneyTrackerTheme.colors.onSurfaceVariant,
            )
        }
        items(report.rows, key = { it.flow.operationId.value.toString() }) { row ->
            TopRow(row, data) { nav.open(OperationEditorRoute(row.flow.operationId.value.toString())) }
        }
    }
}

/**
 * «Топ-10: 312 400 ֏ — 85 % расходов ноября, регулярные скрыты»; incomes that all fit — «Все доходы за период: 3
 * операции».
 */
internal fun topSummary(report: TopReport, params: TopParams, period: AnalyticsPeriod): String {
    val count = report.rows.size
    val incomes = params.kind == TopKind.INCOMES
    if (incomes && count < TOP_LIMIT && !params.excludeRecurring) {
        return "Все доходы за период: $count ${ruPlural(count, "операция", "операции", "операций")}"
    }
    val of = if (incomes) "доходов" else "расходов"
    val when_ = (period as? AnalyticsPeriod.Month)?.let { " ${RuMonths.genitive(it.month)}" } ?: " за период"
    val share = shareText(report.topSum, report.total)?.let { " — $it $of$when_" }.orEmpty()
    val hidden = if (params.excludeRecurring) ", регулярные скрыты" else ""
    return "Топ-$count: ${report.topSum.text()}$share$hidden"
}

/** «10 ноя · Карта Ameria», with a payee — «18 ноя · Ереван Сити», a purchase in another currency — «5 ноя · 20 $». */
internal fun topRowSubtitle(row: TopOperation, refs: AnalyticsRefs): String {
    val flow = row.flow
    val place = when {
        flow.original.currency != flow.amount.currency -> flow.original.text()
        else -> refs.payeeName(flow.payeeId) ?: refs.accountName(flow.accountId)
    }
    return listOfNotNull(RuMonths.shortDay(flow.date), place).joinToString(" · ")
}

@Composable
private fun TopRow(row: TopOperation, data: ReportData<TopReport>, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    val typography = MoneyTrackerTheme.typography
    val flow = row.flow
    val avatar = data.refs.avatar(flow.categoryId)
    val income = flow.type == FlowType.INCOME
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "${row.rank}",
            modifier = Modifier.width(18.dp),
            style = typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.End,
            maxLines = 1,
        )
        CategoryAvatar(avatar.icon, avatar.color, size = 36.dp, iconSize = 20.dp)
        Column(Modifier.weight(1f)) {
            Text(
                data.refs.categoryPathName(flow.categoryId),
                style = typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                NumberText(
                    topRowSubtitle(row, data.refs),
                    modifier = Modifier.weight(1f, fill = false),
                    style = typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                if (flow.recurring != null) MarkLabel("регулярная", icon = MtIcons.PLANNED)
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            NumberText(
                flow.amount.text(if (income) AmountSign.Plus else AmountSign.Minus),
                style = MoneyTrackerTheme.amountTypography.small.copy(fontSize = 15.sp),
                color = if (income) MoneyTrackerTheme.extendedColors.amountIncome else MoneyTrackerTheme.extendedColors.amountExpense,
            )
            row.share?.let { NumberText(percentText(it), style = typography.bodySmall, color = colors.onSurfaceVariant) }
        }
    }
}
