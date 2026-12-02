package app.moneytracker.feature.analytics.ui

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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.report.CalendarMonth
import app.moneytracker.core.analytics.report.CapitalReport
import app.moneytracker.core.analytics.report.CategoriesReport
import app.moneytracker.core.analytics.report.CompareReport
import app.moneytracker.core.analytics.report.IncomeExpenseReport
import app.moneytracker.core.analytics.report.PaceReport
import app.moneytracker.core.analytics.report.PlanFactReport
import app.moneytracker.core.analytics.report.RecurringSummary
import app.moneytracker.core.analytics.report.ReserveReport
import app.moneytracker.core.analytics.report.TopReport
import app.moneytracker.core.analytics.report.TrendDirection
import app.moneytracker.core.analytics.report.TrendsReport
import app.moneytracker.core.analytics.report.WeekdayReport
import app.moneytracker.core.designsystem.chart.BarChart
import app.moneytracker.core.designsystem.chart.BarGroup
import app.moneytracker.core.designsystem.chart.CalendarMonthHeatmap
import app.moneytracker.core.designsystem.chart.HeatDay
import app.moneytracker.core.designsystem.chart.LineSeries
import app.moneytracker.core.designsystem.chart.Sparkline
import app.moneytracker.core.designsystem.chart.TrendBars
import app.moneytracker.core.designsystem.component.CategoryAvatar
import app.moneytracker.core.designsystem.component.DeltaLabel
import app.moneytracker.core.designsystem.component.ReportCard
import app.moneytracker.core.designsystem.component.ShareBarRow
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import app.moneytracker.core.model.money.Money
import app.moneytracker.feature.analytics.state.AnalyticsRefs
import app.moneytracker.feature.analytics.state.RuMonths
import kotlin.math.abs
import app.moneytracker.core.designsystem.chart.HeatLevel as DsHeatLevel

private const val SUMMARY_CATEGORIES = 4
private const val SUMMARY_TRENDS = 3
private const val SUMMARY_MOVERS = 2
private const val SUMMARY_MONTHS = 6

@Composable
private fun SecondaryText(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    Text(
        withCurrencyGlyphs(text),
        modifier = modifier,
        style = MoneyTrackerTheme.typography.bodySmall,
        color = MoneyTrackerTheme.colors.onSurfaceVariant,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun LargeValue(text: String) {
    Text(
        withCurrencyGlyphs(text),
        style = MoneyTrackerTheme.amountTypography.large,
        color = MoneyTrackerTheme.colors.onSurface,
        maxLines = 1,
        softWrap = false,
    )
}

@Composable
private fun AmountText(text: String, style: TextStyle = MoneyTrackerTheme.amountTypography.small) {
    Text(withCurrencyGlyphs(text), style = style, color = MoneyTrackerTheme.colors.onSurface, maxLines = 1, softWrap = false)
}

@Composable
internal fun PaceCard(report: PaceReport, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    val extended = MoneyTrackerTheme.extendedColors
    ReportCard("Темп месяца", onClick, contentSpacing = 4.dp) {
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
                add(LegendMark.Line(extended.chartExpense) to RuMonths.lowerNominative(report.month))
                if (report.baseMonthsUsed > 0) {
                    add(LegendMark.DashedLine(colors.onSurfaceVariant) to paceBaseName(report.month, report.base, report.baseMonthsUsed))
                }
            },
        )
    }
}

@Composable
internal fun TrendsCard(report: TrendsReport.Ready, refs: AnalyticsRefs, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    ReportCard("Тренды", onClick) {
        SecondaryText(trendsSummaryLine(report.window, report.rising.size, report.falling.size), Modifier.padding(bottom = 2.dp))
        (report.rising + report.falling).take(SUMMARY_TRENDS).forEach { trend ->
            val avatar = refs.avatar(trend.categoryId)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                CategoryAvatar(avatar.icon, avatar.color, size = 32.dp, iconSize = 18.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        refs.categoryName(trend.categoryId),
                        style = MoneyTrackerTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                        val up = trend.direction == TrendDirection.RISING
                        MtIcon(if (up) "trending_up" else "trending_down", size = 14.dp, tint = colors.onSurfaceVariant)
                        SecondaryText(
                            listOfNotNull(
                                "${trend.slopePerMonth.text(AmountSign.Explicit)} в месяц",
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
                    color = MoneyTrackerTheme.extendedColors.chartExpense,
                )
            }
        }
    }
}

@Composable
internal fun TrendsPlaceholderCard(report: TrendsReport.NotEnoughHistory) {
    ReportCard("Тренды", onClick = null, placeholder = true, contentSpacing = 6.dp) {
        SecondaryText(
            "Появятся, когда наберётся ${report.required} полных месяцев истории — сейчас ${report.fullMonths}. " +
                "Пока смотрите «Сравнение с обычным».",
        )
        OverviewProgress(report.fullMonths.toFloat() / report.required, Modifier.fillMaxWidth().padding(top = 4.dp))
    }
}

@Composable
internal fun CategoriesCard(report: CategoriesReport, refs: AnalyticsRefs, onClick: () -> Unit) {
    ReportCard("Расходы по категориям", onClick) {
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
internal fun IncomeExpenseCard(report: IncomeExpenseReport, period: AnalyticsPeriod, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    val extended = MoneyTrackerTheme.extendedColors
    ReportCard("Доходы и расходы", onClick) {
        val months = report.months.takeLast(SUMMARY_MONTHS)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Норма сбережений", style = MoneyTrackerTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                LargeValue(report.totals.savingsRate?.let(::savingsRateText) ?: "—")
                val partial = report.clip.isPartial
                val note = buildList {
                    if (report.totals.savingsRate == null) add("доходов не было")
                    if (partial) add("пока, ${period.noun().nominative} идёт")
                    report.averageSavingsRate?.let { add("в среднем ${savingsRateText(it)}") }
                }.joinToString(" · ")
                if (note.isNotEmpty()) SecondaryText(note)
            }
            BarChart(
                groups = months.map { month ->
                    BarGroup(RuMonths.short(month.month), listOf(month.values.income.whole(), month.values.expense.whole()), month.isPartial)
                },
                colors = listOf(extended.chartIncome, extended.chartExpense),
                contentDescription = "Доходы и расходы по месяцам",
                modifier = Modifier.width(150.dp),
                height = 64.dp,
                compact = true,
            )
        }
        val range = if (months.isNotEmpty()) RuMonths.range(months.first().month, months.last().month) else null
        OverviewLegend(
            listOf(LegendMark.Swatch(extended.chartIncome) to "доходы", LegendMark.Swatch(extended.chartExpense) to "расходы"),
            trailing = range,
        )
    }
}

@Composable
internal fun CapitalCard(report: CapitalReport, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    ReportCard("Капитал", onClick, contentSpacing = 4.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                LargeValue(report.total.text())
                SecondaryText("${report.changeSinceMonthStart.text(AmountSign.Explicit)} за месяц · все счета")
            }
            Sparkline(
                listOf(LineSeries(report.points.map { it.total.whole() }, colors.primary, width = 2.dp)),
                Modifier.width(120.dp).height(40.dp),
            )
        }
    }
}

@Composable
internal fun PlanFactCard(report: PlanFactReport.Ready, period: AnalyticsPeriod, refs: AnalyticsRefs, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    ReportCard("Бюджет: план и факт", onClick) {
        val last = report.totals.lastOrNull()
        if (last != null) {
            val isMonth = period is AnalyticsPeriod.Month
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PlanFactLine(if (isMonth) "Распределено" else "Распределено на ${RuMonths.lowerNominative(last.month)}", last.allocated.text())
                PlanFactLine(if (isMonth) "Потрачено" else "Потрачено в ${RuMonths.prepositional(last.month)}", last.spent.text())
            }
        }
        val over = report.envelopes.filter { it.isStableOverspending }.sortedByDescending { it.overspentMonths }
        if (over.isNotEmpty()) {
            val names = namesWithRest(over.map { refs.categoryName(it.categoryId) }, shown = 2)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                MtIcon("error", size = 16.dp, tint = MoneyTrackerTheme.extendedColors.budgetOver)
                Text(
                    "${overspendingTitle(over.map { it.overspentMonths }, report.months.size)}: $names",
                    style = MoneyTrackerTheme.typography.bodySmall,
                    color = MoneyTrackerTheme.extendedColors.budgetOver,
                )
            }
        } else {
            Text("Без перерасхода", style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun PlanFactLine(label: String, amount: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MoneyTrackerTheme.typography.bodyMedium, color = MoneyTrackerTheme.colors.onSurface, modifier = Modifier.weight(1f))
        AmountText(amount, MoneyTrackerTheme.amountTypography.small)
    }
}

@Composable
internal fun PlanFactNotStartedCard(onClick: () -> Unit) {
    ReportCard("Бюджет: план и факт", onClick) {
        SecondaryText("Бюджет ещё не начат — план и факт появятся с первого месяца бюджета")
    }
}

@Composable
internal fun CompareCard(report: CompareReport, period: AnalyticsPeriod, refs: AnalyticsRefs, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    ReportCard("Сравнение с обычным", onClick) {
        val delta = report.delta
        if (!report.baseAvailable || delta == null) {
            SecondaryText("Мало истории для сравнения — нужен хотя бы один полный прошлый месяц")
            return@ReportCard
        }
        Text(compareHead(delta, period, report.clip), style = MoneyTrackerTheme.typography.bodyMedium, color = colors.onSurface)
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

@Composable
internal fun RecurringCard(summary: RecurringSummary, fullMonths: Int, onClick: () -> Unit) {
    val (head, note) = recurringSummaryTexts(summary, fullMonths)
    ReportCard("Подписки и повторяющиеся", onClick, contentSpacing = 4.dp) {
        Text(head, style = MoneyTrackerTheme.typography.bodyMedium, color = MoneyTrackerTheme.colors.onSurface)
        if (note.isNotEmpty()) SecondaryText(note)
    }
}

@Composable
internal fun TopCard(report: TopReport, refs: AnalyticsRefs, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    ReportCard("Крупнейшие операции", onClick, contentSpacing = 6.dp) {
        if (report.rows.isEmpty()) {
            SecondaryText("Расходов за период нет")
            return@ReportCard
        }
        report.rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        refs.categoryPathName(row.flow.categoryId),
                        style = MoneyTrackerTheme.typography.bodyMedium,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(
                        "· ${RuMonths.shortDay(row.flow.date)}",
                        style = MoneyTrackerTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                AmountText(row.flow.amount.text(), MoneyTrackerTheme.amountTypography.small)
            }
        }
    }
}

@Composable
internal fun CalendarCard(calendar: CalendarMonth, weekdays: WeekdayReport, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    ReportCard("Календарь расходов", onClick) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            CalendarMonthHeatmap(
                days = calendar.days.map { day ->
                    HeatDay(day.date.day, DsHeatLevel.valueOf(day.level.name), amountLabel = null, isFuture = day.isFuture)
                },
                leadingBlanks = calendar.month.firstDay.dayOfWeek.ordinal,
                compact = true,
            )
            val max = weekdays.days.firstOrNull { it.isMax && it.average.amountMinor > 0 }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (max == null) {
                    SecondaryText("Расходов не было")
                } else {
                    SecondaryText("Дороже всего")
                    Text(
                        weekdayDative(max.dayOfWeek),
                        style = MoneyTrackerTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.onSurface,
                    )
                    SecondaryText("в среднем ${max.average.text()} за день")
                }
            }
        }
    }
}

@Composable
internal fun ReserveCard(report: ReserveReport, onClick: () -> Unit) {
    val (value, note) = reserveTexts(report.current)
    ReportCard("Запас", onClick, contentSpacing = 4.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            SecondaryText(note, Modifier.weight(1f))
            LargeValue(value)
        }
    }
}

