package app.moneta.feature.analytics.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.report.CategoryDetail
import app.moneta.core.analytics.report.CategoryTrend
import app.moneta.core.analytics.report.ComparisonBase
import app.moneta.core.analytics.report.TrendDirection
import app.moneta.core.analytics.report.category
import app.moneta.core.designsystem.chart.BarChart
import app.moneta.core.designsystem.chart.BarGroup
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.MtExtendedFab
import app.moneta.core.designsystem.component.ShareBarRow
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.tag.TagId
import app.moneta.core.navigation.AnalyticsCategoryRoute
import app.moneta.core.navigation.AnalyticsOpsRoute
import app.moneta.core.navigation.AnalyticsWhyRoute
import app.moneta.feature.analytics.navigation.ReportNav
import app.moneta.feature.analytics.navigation.reportViewModel
import app.moneta.feature.analytics.state.ReportData
import app.moneta.feature.analytics.state.ReportState
import app.moneta.feature.analytics.state.RuMonths
import app.moneta.feature.analytics.state.label
import kotlin.uuid.Uuid

/** One top-level category: twelve months with the average, the trend, the subcategories of the period. */
@Composable
internal fun CategoryScreen(route: AnalyticsCategoryRoute, nav: ReportNav) {
    val id = CategoryId(Uuid.parse(route.categoryId))
    val routeTag = route.tagId?.let { TagId(Uuid.parse(it)) }
    val viewModel = reportViewModel("category-${route.categoryId}-${route.tagId}", routeTag) { book, period, tag ->
        book.category(id, period, ComparisonBase.AVERAGE_3, tag)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val tagId by viewModel.params.collectAsStateWithLifecycle()
    val tagArg = tagId?.value?.toString()
    val ready = state as? ReportState.Ready
    val refs = ready?.data?.refs
    val title = refs?.categoryName(id) ?: ""
    // The pick belongs to the period's last month: another period drops it, a reload of the same one keeps it.
    val lastMonth = ready?.data?.period?.lastMonth?.toString()
    var pickedFor by rememberSaveable { mutableStateOf<String?>(null) }
    var picked by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(lastMonth) {
        if (lastMonth != null && lastMonth != pickedFor) picked = null
    }
    val selected = picked?.takeIf { pickedFor == lastMonth }
    ReportScaffold(
        title = title,
        state = state,
        onBack = nav.back,
        onPeriodChange = viewModel::setPeriod,
        titleLeading = refs?.let { r ->
            {
                val avatar = r.avatar(id)
                CategoryAvatar(avatar.icon, avatar.color, size = 32.dp, iconSize = 18.dp)
            }
        },
        belowPeriod = tagId?.let { tag ->
            { data ->
                RemovableChip(
                    "#${data.refs.tagName(tag).orEmpty()}",
                    onRemove = { viewModel.updateParams { null } },
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                )
            }
        },
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = FabListPadding),
        fab = { data ->
            MtExtendedFab(
                "Операции · ${data.report.operationCount}",
                onClick = { nav.open(AnalyticsOpsRoute(categoryId = route.categoryId, tagId = tagArg)) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                icon = "receipt_long",
            )
        },
    ) { data ->
        val detail = data.report
        val index = (selected ?: detail.months.lastIndex).coerceIn(0, detail.months.lastIndex)
        item("selected") { SelectedMonth(data, index) }
        item("chart") {
            BarChart(
                groups = detail.months.map { BarGroup(RuMonths.short(it.month), listOf(it.amount.whole()), it.isPartial) },
                colors = listOf(MonetaTheme.extendedColors.chartExpense),
                contentDescription = "${data.refs.categoryName(id)} по месяцам, " +
                    "${RuMonths.range(detail.months.first().month, detail.months.last().month)}",
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                selectedIndex = index,
                onSelect = {
                    pickedFor = lastMonth
                    picked = it
                },
                average = detail.average3?.whole(),
                groupDescription = { i -> "${RuMonths.nominative(detail.months[i].month)} ${detail.months[i].month.year}: ${detail.months[i].amount.text()}" },
            )
        }
        item("legend") { CategoryLegend(detail) }
        detail.trend?.takeIf { it.direction != TrendDirection.NONE }?.let { trend ->
            item("trend") {
                TrendPlate(trend) { nav.open(AnalyticsWhyRoute(route.categoryId)) }
            }
        }
        val subs = detail.subcategories.filterNot { it.isParentItself && it.operationCount == 0 }
        if (subs.any { !it.isParentItself }) {
            item("subs-head") {
                val periodName = (data.period as? AnalyticsPeriod.Month)?.let { RuMonths.lowerNominative(it.month) } ?: data.period.label()
                ReportSectionHeader(
                    "Подкатегории · $periodName",
                    trailing = if (detail.subcategories.any { it.delta != null }) "к среднему" else null,
                )
            }
            val max = subs.maxOf { it.amount.amountMinor }.takeIf { it > 0 }?.toFloat() ?: 1f
            subs.forEach { sub ->
                item("sub-${sub.categoryId.value}-${sub.isParentItself}") {
                    val name = if (sub.isParentItself) "Без подкатегории" else data.refs.categoryName(sub.categoryId)
                    ShareBarRow(
                        name = name,
                        amount = sub.amount.text(),
                        fraction = (sub.amount.amountMinor / max).coerceIn(0f, 1f),
                        modifier = Modifier.padding(vertical = 6.dp),
                        share = operationsCount(sub.operationCount),
                        delta = sub.delta?.toDeltaValue(),
                        amountWidth = 96.dp,
                        onClick = {
                            nav.open(
                                AnalyticsOpsRoute(
                                    categoryId = sub.categoryId.value.toString(), includeSubcategories = false, tagId = tagArg,
                                ),
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectedMonth(data: ReportData<CategoryDetail>, index: Int) {
    val colors = MonetaTheme.colors
    val detail = data.report
    val month = detail.months[index]
    val last = detail.months.last()
    val isPeriodMonth = index == detail.months.lastIndex && data.period is AnalyticsPeriod.Month
    val note = if (isPeriodMonth) {
        categoryPeriodNote(detail.delta, detail.shareOfAll, detail.clip)
    } else {
        againstAverageNote(month.amount, detail.average3)
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            monthHeading(month.month, month.isPartial, detail.clip.through, last.month),
            style = MonetaTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
        )
        Text(
            withCurrencyGlyphs(month.amount.text()),
            style = MonetaTheme.amountTypography.large,
            color = colors.onSurface,
            maxLines = 1,
            softWrap = false,
        )
        if (note.isNotEmpty()) {
            Text(withCurrencyGlyphs(note), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun CategoryLegend(detail: CategoryDetail) {
    val colors = MonetaTheme.colors
    val last = detail.months.last()
    val items = buildList {
        detail.average3?.let { average ->
            val from = detail.months[detail.months.lastIndex - 3].month
            val to = detail.months[detail.months.lastIndex - 1].month
            add(LegendMark.DashedLine(colors.onSurface) to "среднее ${shortRange(from, to)} · ${average.number()}")
        }
        if (last.isPartial) {
            add(LegendMark.DashedBox(MonetaTheme.extendedColors.chartExpense) to "${RuMonths.lowerNominative(last.month)} по ${detail.clip.through.day}-е")
        }
    }
    if (items.isNotEmpty()) OverviewLegend(items, Modifier.padding(top = 8.dp))
}

@Composable
private fun TrendPlate(trend: CategoryTrend, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    val rising = trend.direction == TrendDirection.RISING
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clip(MtShapes.md)
            .background(colors.surfaceContainerLow)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(if (rising) "trending_up" else "trending_down", tint = colors.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(
                trendPlateTitle(trend.direction, trend.streakMonths) ?: "",
                style = MonetaTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = colors.onSurface,
            )
            Text(
                withCurrencyGlyphs("${trend.slopePerMonth.text(AmountSign.Explicit)} в месяц · ${if (rising) "почему выросло" else "что изменилось"}"),
                style = MonetaTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        MtIcon("chevron_right", tint = colors.onSurfaceVariant)
    }
}
