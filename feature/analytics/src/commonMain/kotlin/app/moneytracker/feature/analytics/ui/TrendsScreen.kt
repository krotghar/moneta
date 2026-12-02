package app.moneytracker.feature.analytics.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneytracker.core.analytics.report.CategoryTrend
import app.moneytracker.core.analytics.report.TREND_MONTHS
import app.moneytracker.core.analytics.report.TrendsReport
import app.moneytracker.core.analytics.report.trends
import app.moneytracker.core.designsystem.chart.TrendBars
import app.moneytracker.core.designsystem.chart.TrendLine
import app.moneytracker.core.designsystem.component.ButtonVariant
import app.moneytracker.core.designsystem.component.CategoryAvatar
import app.moneytracker.core.designsystem.component.MtButton
import app.moneytracker.core.designsystem.component.MtFilterChip
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import app.moneytracker.core.navigation.AnalyticsCategoriesRoute
import app.moneytracker.core.navigation.AnalyticsCategoryRoute
import app.moneytracker.core.navigation.AnalyticsCompareRoute
import app.moneytracker.feature.analytics.navigation.ReportNav
import app.moneytracker.feature.analytics.navigation.reportViewModel
import app.moneytracker.feature.analytics.state.AnalyticsRefs
import app.moneytracker.feature.analytics.state.RuMonths

private const val LONG_SPAN = 12

@Composable
internal fun TrendsScreen(nav: ReportNav) {
    val viewModel = reportViewModel("trends", TREND_MONTHS) { book, period, span -> book.trends(period, span) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val span by viewModel.params.collectAsStateWithLifecycle()
    var onlyCategory by rememberSaveable { mutableStateOf<String?>(null) }
    ReportScaffold(title = "Тренды", state = state, onBack = nav.back, onPeriodChange = viewModel::setPeriod) { data ->
        when (val report = data.report) {
            is TrendsReport.NotEnoughHistory -> item("short") {
                CenteredNote(
                    icon = "trending_up",
                    title = "Мало истории для трендов",
                    text = notEnoughTrendsText(report.fullMonths, report.required, data.period, data.today),
                    actions = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            OverviewProgress(report.fullMonths.toFloat() / report.required, Modifier.width(200.dp).padding(top = 4.dp))
                            Text(
                                "${report.fullMonths} из ${report.required} месяцев",
                                style = MoneyTrackerTheme.typography.bodySmall,
                                color = MoneyTrackerTheme.colors.onSurfaceVariant,
                            )
                            MtButton(
                                "Сравнить с прошлым месяцем",
                                { nav.open(AnalyticsCompareRoute) },
                                Modifier.padding(top = 12.dp),
                                variant = ButtonVariant.Tonal,
                            )
                        }
                    },
                )
            }
            is TrendsReport.Ready -> {
                val all = report.rising + report.falling
                val shown = onlyCategory?.let { id -> all.filter { it.categoryId.value.toString() == id } } ?: all
                item("controls") {
                    TrendsControls(
                        window = "По полным месяцам: ${RuMonths.range(report.window.first(), report.window.last())}",
                        span = span,
                        onToggleSpan = { viewModel.updateParams { if (it == LONG_SPAN) TREND_MONTHS else LONG_SPAN } },
                        categories = all.map { it.categoryId.value.toString() to data.refs.categoryName(it.categoryId) },
                        selected = onlyCategory,
                        onSelect = { onlyCategory = it },
                    )
                }
                val rising = shown.filter { it in report.rising }
                val falling = shown.filter { it in report.falling }
                if (all.isEmpty()) {
                    item("none") { OverviewInfoNote("Ни одна категория не растёт и не падает стабильно последние 6 месяцев.", Modifier.padding(top = 8.dp)) }
                }
                if (rising.isNotEmpty()) {
                    item("rising") { OverviewSectionHeader("Стабильно растут · ${rising.size}", icon = "trending_up") }
                    rising.forEach { trend ->
                        item("r-${trend.categoryId.value}") {
                            TrendRow(trend, span, data.refs) { nav.open(AnalyticsCategoryRoute(trend.categoryId.value.toString())) }
                        }
                    }
                }
                if (falling.isNotEmpty()) {
                    item("falling") { OverviewSectionHeader("Стабильно падают · ${falling.size}", icon = "trending_down") }
                    falling.forEach { trend ->
                        item("f-${trend.categoryId.value}") {
                            TrendRow(trend, span, data.refs) { nav.open(AnalyticsCategoryRoute(trend.categoryId.value.toString())) }
                        }
                    }
                }
                if (onlyCategory == null && report.withoutTrend.isNotEmpty()) {
                    item("flat") { OverviewSectionHeader("Без явного тренда · ${report.withoutTrend.size}", icon = "trending_flat") }
                    item("flat-row") {
                        FlatRow(namesWithRest(report.withoutTrend.map { data.refs.categoryName(it) })) { nav.open(AnalyticsCategoriesRoute) }
                    }
                }
                item("method") {
                    OverviewInfoNote(
                        "Растёт — линия тренда за 6 месяцев идёт вверх и расход рос минимум в 4 месяцах из 5. " +
                            "Категории меньше ${trendThreshold(data.book.mainCurrency).text()} в месяц не показываем. «К среднему» — насколько категория дорожает " +
                            "за месяц относительно её среднего.",
                        Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TrendsControls(
    window: String,
    span: Int,
    onToggleSpan: () -> Unit,
    categories: List<Pair<String, String>>,
    selected: String?,
    onSelect: (String?) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            window,
            style = MoneyTrackerTheme.typography.bodySmall,
            color = MoneyTrackerTheme.colors.onSurfaceVariant,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MtFilterChip("$span мес.", selected = false, onClick = onToggleSpan, compact = true)
            Box {
                val label = selected?.let { id -> categories.firstOrNull { it.first == id }?.second } ?: "Категории"
                MtFilterChip(label, selected = selected != null, onClick = { menuOpen = true }, dropdown = true, compact = true)
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Все категории") }, onClick = {
                        menuOpen = false
                        onSelect(null)
                    })
                    categories.forEach { (id, name) ->
                        DropdownMenuItem(text = { Text(name) }, onClick = {
                            menuOpen = false
                            onSelect(id)
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun TrendRow(trend: CategoryTrend, span: Int, refs: AnalyticsRefs, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    val avatar = refs.avatar(trend.categoryId)
    val values = trend.series.takeLast(span).map { it.amount.whole() }
    val from = (values.size - TREND_MONTHS).coerceAtLeast(0)
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryAvatar(avatar.icon, avatar.color)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                refs.categoryName(trend.categoryId),
                style = MoneyTrackerTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                buildAnnotatedString {
                    append(withCurrencyGlyphs("${trend.slopePerMonth.text(AmountSign.Explicit)} в месяц · "))
                    withStyle(SpanStyle(color = colors.onSurface)) {
                        append("${signedPercentText(trend.slopeToAverage)} к среднему")
                    }
                },
                style = MoneyTrackerTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        TrendBars(
            values,
            Modifier.width(if (span == LONG_SPAN) 120.dp else 96.dp),
            trend = TrendLine(from, trend.trendStart.whole().toDouble(), trend.trendEnd.whole().toDouble()),
            strongFrom = from,
            barWidth = if (span == LONG_SPAN) 7.dp else 12.dp,
            color = MoneyTrackerTheme.extendedColors.chartExpense,
        )
    }
}

@Composable
private fun FlatRow(text: String, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MoneyTrackerTheme.typography.bodyMedium, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
        MtIcon("chevron_right", tint = colors.onSurfaceVariant)
    }
}
