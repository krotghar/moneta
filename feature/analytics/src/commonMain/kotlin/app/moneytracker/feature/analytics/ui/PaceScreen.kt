package app.moneytracker.feature.analytics.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneytracker.core.analytics.report.EnvelopePaceDetail
import app.moneytracker.core.analytics.report.PACE_WARNING_RATIO
import app.moneytracker.core.analytics.report.PaceBase
import app.moneytracker.core.analytics.report.PaceReport
import app.moneytracker.core.analytics.report.envelopePace
import app.moneytracker.core.analytics.report.pace
import app.moneytracker.core.designsystem.chart.AxisLabel
import app.moneytracker.core.designsystem.chart.ChartGuide
import app.moneytracker.core.designsystem.chart.LineChart
import app.moneytracker.core.designsystem.chart.LineSeries
import app.moneytracker.core.designsystem.chart.ScrubTooltip
import app.moneytracker.core.designsystem.component.MtSegmentedButton
import app.moneytracker.core.designsystem.component.PaceProgress
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.ruPlural
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.navigation.AnalyticsOpsRoute
import app.moneytracker.core.navigation.AnalyticsPaceRoute
import app.moneytracker.feature.analytics.navigation.ReportNav
import app.moneytracker.feature.analytics.navigation.reportViewModel
import app.moneytracker.feature.analytics.state.AnalyticsRefs
import app.moneytracker.feature.analytics.state.RuMonths
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.YearMonth
import kotlinx.datetime.plus
import kotlin.uuid.Uuid

internal data class PaceParams(val base: PaceBase, val envelope: CategoryId?)

internal class PaceData(val report: PaceReport, val envelope: EnvelopePaceDetail?)

/**
 * Темп месяца: the cumulative spending of the month against the base, and the envelopes; tapping an envelope switches
 * the screen into its mode (screen state, opened directly by [AnalyticsPaceRoute.categoryId]).
 */
@Composable
internal fun PaceScreen(route: AnalyticsPaceRoute, nav: ReportNav) {
    val initial = route.categoryId?.let { CategoryId(Uuid.parse(it)) }
    val viewModel = reportViewModel("pace-${route.categoryId}", PaceParams(PaceBase.PREVIOUS_MONTH, initial)) { book, period, params ->
        PaceData(
            report = book.pace(period, params.base),
            envelope = params.envelope?.let { book.envelopePace(it, period, params.base) },
        )
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val params by viewModel.params.collectAsStateWithLifecycle()
    ReportScaffold(
        title = "Темп месяца",
        state = state,
        onBack = nav.back,
        onPeriodChange = viewModel::setPeriod,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
        verticalSpacing = 8.dp,
    ) { data ->
        val report = data.report.report
        val envelopeId = params.envelope
        val detail = data.report.envelope
        if (envelopeId != null) {
            item("chip") {
                RemovableChip(
                    label = "Конверт «${data.refs.categoryName(envelopeId)}»",
                    avatar = data.refs.avatar(envelopeId),
                    onRemove = { viewModel.updateParams { it.copy(envelope = null) } },
                )
            }
        }
        item("head") { PaceHead(report, envelopeId, detail, data.refs) }
        item("base") {
            MtSegmentedButton(
                options = listOf("Прошлый месяц", "Среднее за 3 мес."),
                selectedIndex = params.base.ordinal,
                onSelect = { index -> viewModel.updateParams { it.copy(base = PaceBase.entries[index]) } },
                showCheck = false,
            )
        }
        if (envelopeId != null && detail == null) {
            item("not-started") {
                OverviewInfoNote("Бюджет на этот месяц не начат — темпа конверта нет.", Modifier.padding(top = 8.dp))
            }
            return@ReportScaffold
        }
        item("chart") { PaceChart(report, detail) }
        item("legend") {
            val colors = MoneyTrackerTheme.colors
            val partial = report.through < report.month.lastDay
            val current = RuMonths.lowerNominative(report.month) + if (partial) ", по ${report.through.day}-е" else ""
            OverviewLegend(
                buildList {
                    add(LegendMark.Line(MoneyTrackerTheme.extendedColors.chartExpense) to current)
                    if (report.baseMonthsUsed > 0) {
                        add(LegendMark.DashedLine(colors.onSurfaceVariant) to paceBaseName(report.month, report.base, report.baseMonthsUsed))
                    }
                },
            )
        }
        if (envelopeId == null) {
            item("env-head") {
                OverviewSectionHeader("По конвертам", trailing = "прошло ${percentText(report.elapsedRatio)} месяца")
            }
            if (report.envelopes.isEmpty()) {
                item("env-empty") {
                    OverviewInfoNote("Бюджет на этот месяц не начат — темп по конвертам появится с первого месяца бюджета.")
                }
            }
            val envelopes = report.envelopes.sortedByDescending { it.allocated.amountMinor }
            items(envelopes.size, key = { "env-${envelopes[it].categoryId.value}" }) { index ->
                val envelope = envelopes[index]
                PaceProgress(
                    name = data.refs.categoryName(envelope.categoryId),
                    avatar = data.refs.avatar(envelope.categoryId),
                    spent = envelope.spent.number(),
                    allocated = envelope.allocated.number(),
                    fraction = (envelope.spentRatio ?: 1.0).toFloat(),
                    marker = envelope.elapsedRatio.toFloat(),
                    note = envelopePaceNote(envelope),
                    warning = envelope.isWarning,
                    onClick = { viewModel.updateParams { it.copy(envelope = envelope.categoryId) } },
                )
            }
        } else if (detail != null) {
            item("env-card") { EnvelopeCard(report, detail) }
            item("env-ops") {
                OverviewTextLink(
                    "Операции конверта",
                    onClick = {
                        nav.open(
                            AnalyticsOpsRoute(
                                categoryId = envelopeId.value.toString(),
                                includeSubcategories = false,
                                from = report.month.firstDay.toString(),
                                to = report.month.lastDay.toString(),
                            ),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun PaceHead(report: PaceReport, envelopeId: CategoryId?, detail: EnvelopePaceDetail?, refs: AnalyticsRefs) {
    val colors = MoneyTrackerTheme.colors
    val days = "с 1 по ${RuMonths.day(report.through)}"
    val label = if (envelopeId == null) "Потрачено $days" else "${refs.categoryName(envelopeId)} · потрачено $days"
    val spent = detail?.spent ?: report.spent
    val note = if (envelopeId == null) {
        paceHeadNote(report)
    } else {
        detail?.baseThroughDay?.let { base -> envelopeHeadNote(report, spent, base) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MoneyTrackerTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        Text(
            withCurrencyGlyphs(spent.text()),
            style = MoneyTrackerTheme.amountTypography.large,
            color = colors.onSurface,
            maxLines = 1,
            softWrap = false,
        )
        val shown = note ?: if (report.baseMonthsUsed == 0) "Сравнить не с чем — истории меньше месяца" else null
        if (shown != null) {
            Text(withCurrencyGlyphs(shown), style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

/** The envelope report has no delta: «на N ֏ больше, чем к 18 октября (+N %)» from its two sums. */
private fun envelopeHeadNote(report: PaceReport, spent: Money, base: Money): String {
    val diff = Money(spent.amountMinor - base.amountMinor, spent.currency)
    val percent = if (base.amountMinor != 0L) " (${signedPercentText(diff.amountMinor.toDouble() / base.amountMinor)})" else ""
    return "${moreOrLess(diff)}, ${paceBaseReference(report)}$percent"
}

@Composable
private fun PaceChart(report: PaceReport, detail: EnvelopePaceDetail?) {
    val colors = MoneyTrackerTheme.colors
    val extended = MoneyTrackerTheme.extendedColors
    val length = report.month.lastDay.day
    val cumulative = detail?.cumulative ?: report.cumulative
    val base = detail?.baseCumulative ?: report.baseCumulative
    val partial = report.through < report.month.lastDay
    val series = buildList {
        add(LineSeries(List(length) { cumulative.getOrNull(it)?.whole() }, extended.chartExpense))
        if (base.isNotEmpty()) {
            add(LineSeries(base.map { it.whole() }, colors.onSurfaceVariant, dashed = true, width = 1.5.dp, hollowDot = true))
        }
    }
    val baseName = if (report.base == PaceBase.PREVIOUS_MONTH) RuMonths.lowerNominative(report.month.previous()) else "обычно"
    LineChart(
        series = series,
        contentDescription = "Накопленные траты по дням: ${RuMonths.lowerNominative(report.month)} против ${paceBaseName(report.month, report.base, report.baseMonthsUsed)}",
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        xLabels = monthDayTicks(length).map { AxisLabel(it, "${it + 1}") },
        height = 200.dp,
        guides = detail?.let { listOf(ChartGuide(it.allocated.whole(), colors.primary, "распределено ${it.allocated.number()}")) }.orEmpty(),
        todayIndex = if (partial) cumulative.lastIndex.takeIf { it >= 0 } else null,
        tooltip = { index ->
            val lines = buildList {
                cumulative.getOrNull(index)?.let { add("${RuMonths.lowerNominative(report.month)} · ${it.text()}") }
                base.getOrNull(index)?.let { add("$baseName · ${it.text()}") }
            }
            ScrubTooltip(RuMonths.day(dayOfMonth(report.month, index)), lines)
        },
    )
}

private fun YearMonth.previous(): YearMonth = plus(-1, DateTimeUnit.MONTH)

@Composable
private fun EnvelopeCard(report: PaceReport, detail: EnvelopePaceDetail) {
    val colors = MoneyTrackerTheme.colors
    val extended = MoneyTrackerTheme.extendedColors
    val partial = report.through < report.month.lastDay
    val day = report.through.day
    val baseDate = report.baseDate
    val baseLabel = when {
        report.base == PaceBase.AVERAGE_3 -> if (partial) "Обычно к $day-му" else "Обычно за месяц"
        partial && baseDate != null -> "К ${RuMonths.day(baseDate)}"
        else -> "За ${RuMonths.lowerNominative(report.month.previous())}"
    }
    val over = detail.remaining.amountMinor < 0
    val warn = !over && detail.allocated.amountMinor > 0 &&
        detail.spent.amountMinor.toDouble() / detail.allocated.amountMinor > PACE_WARNING_RATIO
    val leftLabel = when {
        over -> "Перерасход"
        detail.daysLeft > 0 -> "Осталось на ${detail.daysLeft} ${ruPlural(detail.daysLeft, "день", "дня", "дней")}"
        else -> "Осталось"
    }
    val leftColor = when {
        over -> extended.budgetOver
        warn -> extended.budgetWarn
        else -> colors.onSurface
    }
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp).clip(MtShapes.lg).background(colors.surfaceContainerLow)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        EnvelopeLine("Распределено на ${RuMonths.lowerNominative(report.month)}", detail.allocated.text())
        EnvelopeLine(if (partial) "Потрачено к $day-му" else "Потрачено", detail.spent.text(AmountSign.Auto))
        detail.baseThroughDay?.let { EnvelopeLine(baseLabel, it.text(AmountSign.Auto)) }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.outlineVariant))
        EnvelopeLine(leftLabel, detail.remaining.abs().text(), leftColor)
    }
}

private fun Money.abs(): Money = if (amountMinor < 0) Money(-amountMinor, currency) else this

@Composable
private fun EnvelopeLine(label: String, amount: String, amountColor: Color = Color.Unspecified) {
    val colors = MoneyTrackerTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MoneyTrackerTheme.typography.bodyMedium, color = colors.onSurface, modifier = Modifier.weight(1f))
        Text(
            withCurrencyGlyphs(amount),
            style = MoneyTrackerTheme.amountTypography.small,
            color = if (amountColor == Color.Unspecified) colors.onSurface else amountColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}
