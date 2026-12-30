package app.moneta.feature.analytics.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.report.CategoriesReport
import app.moneta.core.analytics.report.CompareReport
import app.moneta.core.analytics.report.PaceReport
import app.moneta.core.analytics.report.TrendDirection
import app.moneta.core.analytics.report.TrendsReport
import app.moneta.core.designsystem.chart.LineSeries
import app.moneta.core.designsystem.chart.Sparkline
import app.moneta.core.designsystem.chart.TrendBars
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.DeltaLabel
import app.moneta.core.designsystem.component.ReportCard
import app.moneta.core.designsystem.component.ShareBarRow
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.nearAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.text.ReportName
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.Money
import app.moneta.feature.analytics.state.AnalyticsRefs
import kotlin.math.abs

private const val SUMMARY_CATEGORIES = 4
private const val SUMMARY_TRENDS = 3
private const val SUMMARY_MOVERS = 2
private const val SUMMARY_MONTHS = 6

@Composable
private fun SecondaryText(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    Text(
        withCurrencyGlyphs(text),
        modifier = modifier,
        style = MonetaTheme.typography.bodySmall,
        color = MonetaTheme.colors.onSurfaceVariant,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun LargeValue(text: String) {
    Text(
        withCurrencyGlyphs(text),
        style = MonetaTheme.amountTypography.large,
        color = MonetaTheme.colors.onSurface,
        maxLines = 1,
        softWrap = false,
    )
}

@Composable
internal fun PaceCard(report: PaceReport, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    val extended = MonetaTheme.extendedColors
    ReportCard(ReportName.Pace.title, onClick, modifier, contentSpacing = 4.dp) {
        LargeValue(report.spent.text())
        SecondaryText(paceSummaryNote(report))
        val length = report.month.lastDay.day
        val current = List(length) { day -> report.cumulative.getOrNull(day)?.whole() }
        val series = buildList {
            add(LineSeries(current, extended.chartExpense))
            if (report.baseCumulative.isNotEmpty()) {
                add(LineSeries(report.baseCumulative.map { it.whole() }, colors.onSurfaceVariant, dashed = true, width = 1.5.dp))
            }
        }
        Column(Modifier.padding(top = 8.dp)) {
            Sparkline(
                series,
                Modifier.fillMaxWidth().height(83.dp),
                dotIndex = report.cumulative.lastIndex.takeIf { it >= 0 },
                dotRingColor = colors.surfaceContainerLow,
            )
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.outlineVariant))
        }
        OverviewLegend(
            buildList {
                add(LegendMark.Line(extended.chartExpense) to RuDates.nominative(report.month))
                if (report.baseMonthsUsed > 0) {
                    add(LegendMark.DashedLine(colors.onSurfaceVariant) to paceBaseName(report.month, report.base, report.baseMonthsUsed))
                }
            },
        )
    }
}

@Composable
internal fun TrendsCard(report: TrendsReport.Ready, refs: AnalyticsRefs, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    ReportCard("Тренды", onClick, modifier) {
        SecondaryText(trendsSummaryLine(report.window, report.rising.size, report.falling.size), Modifier.padding(bottom = 2.dp))
        (report.rising + report.falling).take(SUMMARY_TRENDS).forEach { trend ->
            val avatar = refs.avatar(trend.categoryId)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                CategoryAvatar(avatar.icon, avatar.color, size = 32.dp, iconSize = 18.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        refs.categoryName(trend.categoryId),
                        style = MonetaTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                        val up = trend.direction == TrendDirection.RISING
                        MtIcon(if (up) "trending_up" else "trending_down", size = 14.dp, tint = colors.onSurfaceVariant)
                        SecondaryText(
                            listOfNotNull(
                                "${nearAmount(trend.slopePerMonth, AmountSign.Explicit)} в месяц",
                                trendStreakText(trend.direction, trend.streakMonths),
                            ).joinToString(" · "),
                            maxLines = 1,
                        )
                    }
                }
                val last = trend.series.takeLast(SUMMARY_MONTHS).map { it.amount.whole() }
                TrendBars(
                    last,
                    Modifier.width(64.dp),
                    strongFrom = last.lastIndex,
                    strongAlpha = 1f,
                    weakAlpha = 0.45f,
                    barWidth = 8.dp,
                    height = 28.dp,
                    color = MonetaTheme.extendedColors.chartExpense,
                )
            }
        }
    }
}

@Composable
internal fun CategoriesCard(report: CategoriesReport, refs: AnalyticsRefs, modifier: Modifier = Modifier, onClick: () -> Unit) {
    ReportCard(ReportName.Categories.title, onClick, modifier) {
        val rows = report.rows.filter { it.amount.amountMinor > 0 }
        if (rows.isEmpty()) {
            SecondaryText("Расходов за период нет")
            return@ReportCard
        }
        val max = rows.first().amount.amountMinor.toFloat()
        rows.take(SUMMARY_CATEGORIES).forEach { row ->
            ShareBarRow(
                name = refs.categoryName(row.categoryId),
                amount = row.amount.text(),
                fraction = row.amount.amountMinor / max,
                share = percentText(row.share),
                compact = true,
            )
        }
        val rest = rows.drop(SUMMARY_CATEGORIES)
        if (rest.isNotEmpty()) {
            val restSum = Money(rest.sumOf { it.amount.amountMinor }, report.total.currency)
            SecondaryText("и ещё ${categoriesCount(rest.size)} · ${restSum.text()}")
        }
    }
}

@Composable
internal fun CompareCard(
    report: CompareReport,
    period: AnalyticsPeriod,
    refs: AnalyticsRefs,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MonetaTheme.colors
    ReportCard(ReportName.Compare.title, onClick, modifier) {
        val delta = report.delta
        if (!report.baseAvailable || delta == null) {
            SecondaryText("Мало истории для сравнения — нужен хотя бы один полный прошлый месяц")
            return@ReportCard
        }
        Text(compareHead(delta, period, report.clip), style = MonetaTheme.typography.bodyMedium, color = colors.onSurface)
        (report.increased + report.decreased)
            .sortedByDescending { abs(it.delta.diff.amountMinor) }
            .take(SUMMARY_MOVERS)
            .forEach { mover ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    SecondaryText(refs.categoryName(mover.categoryId), Modifier.weight(1f), maxLines = 1)
                    DeltaLabel(mover.delta.toDeltaValue(withCurrency = true))
                }
            }
    }
}
