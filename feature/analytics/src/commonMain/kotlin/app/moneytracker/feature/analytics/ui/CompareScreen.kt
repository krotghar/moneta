package app.moneytracker.feature.analytics.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.report.CategoryDelta
import app.moneytracker.core.analytics.report.CompareReport
import app.moneytracker.core.analytics.report.ComparisonBase
import app.moneytracker.core.analytics.report.DeltaHint
import app.moneytracker.core.analytics.report.compare
import app.moneytracker.core.designsystem.component.CategoryAvatar
import app.moneytracker.core.designsystem.component.MtSegmentedButton
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import app.moneytracker.core.navigation.AnalyticsCategoryRoute
import app.moneytracker.core.navigation.AnalyticsWhyRoute
import app.moneytracker.feature.analytics.navigation.ReportNav
import app.moneytracker.feature.analytics.navigation.reportViewModel
import app.moneytracker.feature.analytics.state.ReportData
import app.moneytracker.feature.analytics.state.RuMonths
import kotlinx.datetime.yearMonth

@Composable
internal fun CompareScreen(nav: ReportNav) {
    val viewModel = reportViewModel("compare", ComparisonBase.PREVIOUS) { book, period, base -> book.compare(period, base) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val base by viewModel.params.collectAsStateWithLifecycle()
    ReportScaffold(
        title = "Сравнение с обычным",
        state = state,
        onBack = nav.back,
        onPeriodChange = viewModel::setPeriod,
        verticalSpacing = 8.dp,
    ) { data ->
        item(key = "base") {
            MtSegmentedButton(
                options = comparisonBaseOptions(data.period),
                selectedIndex = base.ordinal,
                onSelect = { index -> viewModel.updateParams { ComparisonBase.entries[index] } },
                showCheck = false,
            )
        }
        compareContent(data, nav)
    }
}

private fun LazyListScope.compareContent(data: ReportData<CompareReport>, nav: ReportNav) {
    val report = data.report
    val clip = report.clip
    if (data.book.isEmpty || clip.isFuture) {
        item(key = "empty") {
            CenteredNote("bar_chart", "Пока не с чем сравнивать", "Здесь появится сравнение, когда будут расходы.")
        }
        return
    }
    if (!report.baseAvailable) {
        item(key = "no-base") {
            val (title, text) = noBaseTexts(report.base, data.book.historyStart, data.book.fullMonthsOfHistory)
            CenteredNote("history", title, text)
        }
        return
    }
    item(key = "sums") {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SumColumn(currentLabel(clip), report.current.text(), emphasized = true, modifier = Modifier.weight(1f))
            SumColumn(baseLabel(report.base, clip), report.baseAmount?.text().orEmpty(), emphasized = false, modifier = Modifier.weight(1f))
        }
    }
    report.delta?.let { delta ->
        item(key = "headline") {
            NumberText(
                compareHeadline(delta.diff, delta.ratio, report.base, clip.period),
                style = MoneyTrackerTheme.typography.bodyMedium,
                bold = true,
            )
        }
    }
    val baseName = report.base.name
    if (report.increased.isNotEmpty()) {
        item(key = "up-title") { GroupTitle("Больше обычного", icon = "arrow_upward") }
        items(report.increased, key = { "up-${it.categoryId.value}" }) { row ->
            CompareRow(row, data) { nav.open(AnalyticsWhyRoute(row.categoryId.value.toString(), baseName)) }
        }
    }
    if (report.decreased.isNotEmpty()) {
        item(key = "down-title") { GroupTitle("Меньше обычного", icon = "arrow_downward") }
        items(report.decreased, key = { "down-${it.categoryId.value}" }) { row ->
            CompareRow(row, data) { nav.open(AnalyticsCategoryRoute(row.categoryId.value.toString())) }
        }
    }
    item(key = "foot") {
        NumberFootnote(compareFootnote(report.base, clip, compareThreshold(data.book.mainCurrency)))
    }
}

@Composable
private fun NumberFootnote(text: String) {
    Text(
        withCurrencyGlyphs(text),
        modifier = Modifier.padding(top = 4.dp),
        style = MoneyTrackerTheme.typography.bodySmall,
        color = MoneyTrackerTheme.colors.onSurfaceVariant,
    )
}

@Composable
private fun SumColumn(label: String, amount: String, emphasized: Boolean, modifier: Modifier = Modifier) {
    val colors = MoneyTrackerTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MoneyTrackerTheme.typography.labelMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        NumberText(
            amount,
            style = MoneyTrackerTheme.amountTypography.medium.copy(fontSize = 20.sp),
            color = if (emphasized) colors.onSurface else colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun CompareRow(row: CategoryDelta, data: ReportData<CompareReport>, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    val typography = MoneyTrackerTheme.typography
    val avatar = data.refs.avatar(row.categoryId)
    val delta = row.delta
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryAvatar(avatar.icon, avatar.color, size = 32.dp, iconSize = 18.dp)
        Column(Modifier.weight(1f)) {
            Text(data.refs.categoryName(row.categoryId), style = typography.bodyLarge, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            NumberText(compareRowHint(row, data.period), style = typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            NumberText(delta.diff.text(AmountSign.Explicit), style = MoneyTrackerTheme.amountTypography.small.copy(fontSize = 15.sp))
            val percent = delta.ratio?.let(::signedPercentText).orEmpty()
            NumberText(percent, style = typography.bodySmall, color = colors.onSurfaceVariant)
        }
        MtIcon("chevron_right", size = 20.dp, tint = colors.onSurfaceVariant)
    }
}

/** «21 600 → 28 900», «новая в этом месяце», «подорожала с ноября». */
private fun compareRowHint(row: CategoryDelta, period: AnalyticsPeriod): String = when (val hint = row.hint) {
    DeltaHint.NewCategory -> if (period is AnalyticsPeriod.Month) "новая в этом месяце" else "новая в этом периоде"
    is DeltaHint.PriceIncrease -> "подорожала с ${RuMonths.genitive(hint.since.yearMonth)}"
    null -> "${row.delta.base.number(AmountSign.Auto)} → ${row.delta.current.number(AmountSign.Auto)}"
}
