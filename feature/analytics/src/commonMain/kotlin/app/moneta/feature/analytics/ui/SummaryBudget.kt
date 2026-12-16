package app.moneta.feature.analytics.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.moneta.core.analytics.report.AnalyticsSummary
import app.moneta.core.analytics.report.IncomeExpenseReport
import app.moneta.core.analytics.report.PaceReport
import app.moneta.core.analytics.report.PlanFactReport
import app.moneta.core.analytics.report.TrendsReport
import app.moneta.core.designsystem.component.ReportCard
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.navigation.AnalyticsAgeOfMoneyRoute
import app.moneta.core.navigation.AnalyticsCalendarRoute
import app.moneta.core.navigation.AnalyticsCapitalRoute
import app.moneta.core.navigation.AnalyticsIncomeExpenseRoute
import app.moneta.core.navigation.AnalyticsPayeesRoute
import app.moneta.core.navigation.AnalyticsPlanFactRoute
import app.moneta.core.navigation.AnalyticsRecurringRoute
import app.moneta.core.navigation.AnalyticsReserveRoute
import app.moneta.core.navigation.AnalyticsReviewRoute
import app.moneta.core.navigation.AnalyticsTopRoute
import app.moneta.core.navigation.AnalyticsTrendsRoute
import app.moneta.core.navigation.Route
import app.moneta.feature.analytics.state.AnalyticsRefs
import app.moneta.feature.analytics.state.RuMonths
import app.moneta.feature.analytics.state.label
import kotlin.math.abs

private const val SHOWN_OVERSPENT = 2

/** The first summary card: the month of the envelopes — what is left (or overspent) and which envelopes are over. */
internal data class BudgetMonthUi(
    val title: String,
    val label: String,
    val value: String,
    val over: Boolean,
    val fraction: Float,
    /** The passed share of the month; `null` when the month is over. */
    val marker: Float?,
    val spentLine: String,
    val elapsedLine: String?,
    /** Envelopes that spent more than they had, the biggest overspending first. */
    val overspent: List<CategoryId>,
    /** «и ещё 20 000 ֏ без категории»: spending outside the envelopes, not in the sums above; `null` without it. */
    val uncategorizedLine: String?,
)

/**
 * Sums the envelopes of the pace month — the same numbers as «По конвертам» on the pace screen: what they had, what
 * they spent and what is left. «Без категории» is no envelope: its spending is a line of its own.
 */
internal fun budgetMonthUi(report: PaceReport): BudgetMonthUi {
    val currency = report.spent.currency
    val had = report.envelopes.sumOf { it.budget.amountMinor }
    val spent = report.envelopes.sumOf { it.spent.amountMinor }
    val left = had - spent
    val partial = report.through < report.month.lastDay
    val fraction = when {
        had > 0 -> (spent.toDouble() / had).toFloat().coerceIn(0f, 1f)
        spent > 0 -> 1f
        else -> 0f
    }
    return BudgetMonthUi(
        title = "Бюджет ${RuMonths.genitive(report.month)}",
        label = if (left < 0) "Перерасход" else "Осталось в конвертах",
        value = Money(abs(left), currency).text(),
        over = left < 0,
        fraction = fraction,
        marker = report.elapsedRatio.toFloat().takeIf { partial },
        spentLine = "потрачено ${Money(spent, currency).number()} из ${Money(had, currency).number()}",
        elapsedLine = if (partial) "прошло ${percentText(report.elapsedRatio)} месяца" else null,
        overspent = report.envelopes
            .filter { it.spent.amountMinor > it.budget.amountMinor }
            .sortedByDescending { it.spent.amountMinor - it.budget.amountMinor }
            .map { it.categoryId },
        uncategorizedLine = report.uncategorizedSpent.takeIf { it.amountMinor > 0 }?.let { "и ещё ${it.text()} без категории" },
    )
}

/** «2 конверта в перерасходе: Подписки, Кафе», «5 конвертов в перерасходе: Подписки, Кафе и ещё 3». */
internal fun overspentEnvelopesText(names: List<String>): String =
    "${names.size} ${ruPlural(names.size, "конверт", "конверта", "конвертов")} в перерасходе: ${namesWithRest(names, SHOWN_OVERSPENT)}"

@Composable
internal fun BudgetMonthCard(report: PaceReport, refs: AnalyticsRefs, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val ui = budgetMonthUi(report)
    val colors = MonetaTheme.colors
    val extended = MonetaTheme.extendedColors
    ReportCard(ui.title, onClick, modifier, contentSpacing = 4.dp) {
        Text(ui.label, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        Text(
            withCurrencyGlyphs(ui.value),
            style = MonetaTheme.amountTypography.large,
            color = if (ui.over) extended.budgetOver else colors.onSurface,
            maxLines = 1,
            softWrap = false,
        )
        BudgetBar(ui.fraction, ui.marker, if (ui.over) extended.budgetOver else extended.budgetOk, Modifier.padding(vertical = 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                withCurrencyGlyphs(ui.spentLine),
                style = MonetaTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            ui.elapsedLine?.let {
                Text(it, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, softWrap = false)
            }
        }
        if (ui.overspent.isEmpty()) {
            Text("Без перерасхода", style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        } else {
            Row(
                Modifier.padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MtIcon("error", size = 16.dp, tint = extended.budgetOver)
                Text(
                    overspentEnvelopesText(ui.overspent.map(refs::categoryName)),
                    style = MonetaTheme.typography.bodySmall,
                    color = extended.budgetOver,
                )
            }
        }
        ui.uncategorizedLine?.let {
            Text(withCurrencyGlyphs(it), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun BudgetBar(fraction: Float, marker: Float?, color: Color, modifier: Modifier = Modifier) {
    val colors = MonetaTheme.colors
    BoxWithConstraints(modifier.fillMaxWidth().height(8.dp)) {
        Box(Modifier.fillMaxWidth().height(8.dp).clip(MtShapes.xs).background(colors.surfaceContainerHighest)) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(color))
        }
        if (marker != null) {
            Box(
                Modifier
                    .offset(x = maxWidth * marker.coerceIn(0f, 1f) - 1.dp)
                    .requiredSize(2.dp, 14.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(colors.onSurface),
            )
        }
    }
}

@Composable
internal fun BudgetNotStartedCard(modifier: Modifier = Modifier, onClick: () -> Unit) {
    ReportCard("Бюджет месяца", onClick, modifier) {
        Text(
            "Бюджет ещё не начат — итог по конвертам появится с первого месяца бюджета",
            style = MonetaTheme.typography.bodySmall,
            color = MonetaTheme.colors.onSurfaceVariant,
        )
    }
}

/** The trends get a card only while some category keeps growing; otherwise they are a line of «Ещё отчёты». */
internal fun trendsAsCard(trends: TrendsReport): Boolean = trends is TrendsReport.Ready && trends.rising.isNotEmpty()

/** A line of «Ещё отчёты»: an icon, the report and its one number. */
internal data class MoreReport(val icon: String, val title: String, val value: String?, val route: Route)

/** «Тренды» as a line: how much history is missing, or what is falling when nothing grows. */
internal fun trendsLineValue(trends: TrendsReport): String = when (trends) {
    is TrendsReport.NotEnoughHistory -> "${trends.fullMonths} из ${trends.required} мес."
    is TrendsReport.Ready -> if (trends.falling.isEmpty()) "роста нет" else "падают ${trends.falling.size}"
}

/** The savings rate of the period, or the average one while the period has no income yet. */
internal fun incomeLineValue(report: IncomeExpenseReport): String? =
    report.totals.savingsRate?.let { "норма ${savingsRateText(it)}" }
        ?: report.averageSavingsRate?.let { "в среднем ${savingsRateText(it)}" }

internal fun planFactLineValue(report: PlanFactReport): String? = when (report) {
    is PlanFactReport.Ready -> report.envelopes.count { it.isStableOverspending }.let { if (it > 0) "перерасход у $it" else "без перерасхода" }
    PlanFactReport.BudgetNotStarted -> null
}

/** «в среднем 7 899 ֏ в день» over the passed days of the pace month (the calendar shows that month too). */
internal fun perDayLineValue(report: PaceReport): String? {
    val days = report.cumulative.size
    if (days == 0 || report.spent.amountMinor <= 0) return null
    return "в среднем ${Money(report.spent.amountMinor / days, report.spent.currency).text()} в день"
}

internal fun moreReports(summary: AnalyticsSummary): List<MoreReport> = buildList {
    add(MoreReport("auto_awesome", "Итоги", reviewPeriod(summary.clip.period, summary.clip.through).label(), AnalyticsReviewRoute()))
    if (!trendsAsCard(summary.trends)) add(MoreReport("trending_up", "Тренды", trendsLineValue(summary.trends), AnalyticsTrendsRoute))
    add(MoreReport("bar_chart", "Доходы и расходы", incomeLineValue(summary.incomeExpense), AnalyticsIncomeExpenseRoute))
    add(MoreReport("fact_check", "План и факт", planFactLineValue(summary.planFact), AnalyticsPlanFactRoute))
    add(MoreReport("event_repeat", "Подписки", summary.recurring.count.takeIf { it > 0 }?.toString(), AnalyticsRecurringRoute))
    add(MoreReport("format_list_numbered", "Крупнейшие", summary.top.rows.firstOrNull()?.flow?.amount?.text(), AnalyticsTopRoute))
    add(MoreReport("storefront", "Получатели", null, AnalyticsPayeesRoute))
    add(MoreReport("calendar_month", "Календарь", perDayLineValue(summary.pace), AnalyticsCalendarRoute))
    add(MoreReport("account_balance", "Капитал", summary.capital.total.text(), AnalyticsCapitalRoute))
    add(MoreReport("savings", "Запас", reserveTexts(summary.reserve.current).first, AnalyticsReserveRoute))
    add(MoreReport("hourglass", "Возраст денег", ageLineValue(summary.ageOfMoney.current.days), AnalyticsAgeOfMoneyRoute))
}

@Composable
internal fun MoreReportsList(reports: List<MoreReport>, onOpen: (Route) -> Unit, opened: Route? = null, wide: Boolean = false) {
    val colors = MonetaTheme.colors
    Column(Modifier.fillMaxWidth().clip(MtShapes.lg).background(colors.surfaceContainerLow)) {
        reports.forEachIndexed { index, report ->
            if (index > 0) Box(Modifier.fillMaxWidth().padding(start = 52.dp).height(1.dp).background(colors.outlineVariant))
            val isOpened = wide && report.route == opened
            Row(
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (wide) {
                            Modifier
                                .background(if (isOpened) colors.secondaryContainer else Color.Transparent)
                                .selectable(isOpened, role = Role.Button) { onOpen(report.route) }
                        } else {
                            Modifier.clickable(role = Role.Button) { onOpen(report.route) }
                        },
                    )
                    .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MtIcon(report.icon, size = 24.dp, tint = colors.onSurfaceVariant)
                Text(report.title, style = MonetaTheme.typography.bodyLarge, color = colors.onSurface, maxLines = 1, softWrap = false)
                Text(
                    withCurrencyGlyphs(report.value.orEmpty()),
                    style = MonetaTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                MtIcon("chevron_right", size = 20.dp, tint = colors.onSurfaceVariant)
            }
        }
    }
}
