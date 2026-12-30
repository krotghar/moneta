package app.moneta.feature.analytics.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneta.core.analytics.report.ReservePoint
import app.moneta.core.analytics.report.ReserveReport
import app.moneta.core.analytics.report.SavingsAccount
import app.moneta.core.analytics.report.reserve
import app.moneta.core.designsystem.chart.AxisLabel
import app.moneta.core.designsystem.chart.LineChart
import app.moneta.core.designsystem.chart.LineSeries
import app.moneta.core.designsystem.chart.ScrubTooltip
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.designsystem.text.ReportName
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.money.CurrencyCode
import app.moneta.feature.analytics.navigation.ReportNav
import app.moneta.feature.analytics.navigation.reportViewModel
import app.moneta.feature.analytics.state.ReportData
import kotlin.math.roundToLong
import kotlinx.datetime.LocalDate

private const val RESERVE_MONTHS = 12
private const val FULL_WINDOW = 6

/** The chart keeps hundredths of a month in whole units. */
private const val CHART_SCALE = 100.0

@Composable
internal fun ReserveScreen(nav: ReportNav) {
    val viewModel = reportViewModel("reserve", Unit) { book, period, _ -> book.reserve(period, RESERVE_MONTHS) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    ReportScaffold(
        title = ReportName.Reserve.title,
        state = state,
        onBack = nav.back,
        onPeriodChange = viewModel::setPeriod,
        verticalSpacing = 8.dp,
    ) { data ->
        if (data.book.isEmpty) {
            item { NoOperationsNote(nav) }
            return@ReportScaffold
        }
        val report = data.report
        item(key = "head") { ReserveHead(report.current, report, data.today) }
        if (data.book.warnings.isNotEmpty()) item { MissingRatePlate(data.book.warnings.size) }
        item(key = "formula") { ReserveFormula(report.current) }
        if (report.points.count { it.months != null } >= 2) item(key = "chart") { ReserveChart(report.points) }
        item(key = "accounts-head") {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                ReportSectionHeader("Учитывать в сбережениях")
                Text(
                    "Только счета вне бюджета. Бюджетные счета — оборотные деньги на текущие траты, в запас не входят.",
                    style = MonetaTheme.typography.bodySmall,
                    color = MonetaTheme.colors.onSurfaceVariant,
                )
            }
        }
        if (report.accounts.isEmpty()) {
            item {
                Text(
                    "Счетов вне бюджета пока нет — запасу не из чего складываться.",
                    style = MonetaTheme.typography.bodyMedium,
                    color = MonetaTheme.colors.onSurfaceVariant,
                )
            }
        }
        report.accounts.forEach { account ->
            item(key = account.accountId.value.toString()) {
                AccountSwitchRow(account, data) { value -> viewModel.setCountInSavings(account.accountId, value) }
            }
        }
    }
}

@Composable
internal fun ReserveHead(current: ReservePoint, report: ReserveReport, today: LocalDate) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    val months = current.months
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Без доходов хватит примерно на", style = typography.labelMedium, color = colors.onSurfaceVariant)
        if (months == null) {
            Text(
                noReserveText(current),
                style = typography.bodyMedium,
                color = colors.onSurface,
                modifier = Modifier.padding(top = 4.dp),
            )
            return@Column
        }
        Text(
            (if (current.isRough) "≈ " else "") + reserveMonthsText(months),
            style = MonetaTheme.amountTypography.large.copy(fontSize = 36.sp, lineHeight = 44.sp),
            color = colors.onSurface,
            maxLines = 1,
            softWrap = false,
        )
        val note = if (current.isRough) roughNote(current, today) else reserveChangeText(report.changeMonth, report.changeYear)
        if (note != null) Text(note, style = typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

/** Why there is no number: no full month yet, or nothing spent in the window. */
private fun noReserveText(current: ReservePoint): String = if (current.averageExpense == null) {
    "Пока не посчитать: нужен хотя бы один полный месяц истории, чтобы знать средний расход."
} else {
    "Пока не посчитать: в прошлых месяцах не было расходов."
}

/** «по 2 месяцам истории — пока грубо, уточнится к марту». */
private fun roughNote(current: ReservePoint, today: LocalDate): String {
    val used = current.monthsUsed
    val words = ruPlural(used, "месяцу", "месяцам", "месяцам")
    val fullAt = current.month.shiftedBy(FULL_WINDOW - used)
    return "по $used $words истории — пока грубо, уточнится ${byMonthText(fullAt, today)}"
}

@Composable
internal fun ReserveFormula(current: ReservePoint) {
    val average = current.averageExpense
    MoneyCard {
        MoneyLine("Накопления вне бюджета", current.savings.text(AmountSign.Auto))
        if (average != null) {
            MoneyLine("Средний расход в месяц", "÷ ${average.text(AmountSign.Auto)}")
            Text(
                windowText(current),
                style = MonetaTheme.typography.bodySmall,
                color = MonetaTheme.colors.onSurfaceVariant,
            )
        }
    }
}

/** «Среднее за 6 полных месяцев (май – октябрь), …» or «Среднее за сентябрь – октябрь: полных месяцев пока 2.» */
private fun windowText(current: ReservePoint): String {
    val used = current.monthsUsed
    val from = current.month.shiftedBy(-used)
    val to = current.month.shiftedBy(-1)
    val span = if (from == to) RuDates.nominative(from) else RuDates.range(from, to)
    return if (current.isRough) {
        "Среднее за $span: ${ruPluralFull(used)} пока $used."
    } else {
        "Среднее за $used полных месяцев ($span), расходы как в бюджете. Переводы в накопления не считаются."
    }
}

private fun ruPluralFull(n: Int): String = if (n == 1) "полный месяц" else "полных месяцев"

@Composable
internal fun ReserveChart(all: List<ReservePoint>, height: Dp = 124.dp) {
    val points = all.dropWhile { it.months == null }
    if (points.size < 2) return
    val values = points.map { point -> point.months?.let { (it * CHART_SCALE).roundToLong() } }
    val known = values.filterNotNull()
    val low = known.min()
    val high = known.max()
    val range = roundChartRange(low, high, listOf(50L, 100L, 200L, 500L, 1000L))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ChartTitle("Как менялся", "на конец месяца")
        val first = points.first().month
        val last = points.last().month
        LineChart(
            series = listOf(LineSeries(values, MonetaTheme.colors.primary)),
            contentDescription = "Запас в месяцах с ${RuDates.nominative(first)} ${first.year} по ${RuDates.nominative(last)} ${last.year}",
            xLabels = listOf(AxisLabel(0, "${RuDates.monthShort(first)} ${first.year}"), AxisLabel(points.lastIndex, RuDates.monthShort(last))),
            height = height,
            todayIndex = points.lastIndex.takeIf { values.last() != null },
            yMin = range.first,
            yMax = range.last,
            yLabel = { "${chartMonthsLabel(it)} мес." },
            tooltip = { index -> ScrubTooltip(RuDates.dayMonth(points[index].date), pointLines(points[index])) },
            pointDescription = { index -> (listOf(RuDates.dayMonth(points[index].date)) + pointLines(points[index])).joinToString(", ") },
        )
    }
}

private fun pointLines(point: ReservePoint): List<String> = listOf(
    point.months?.let { reserveMonthsText(it) } ?: "не посчитать",
    "накопления ${point.savings.text(AmountSign.Auto)}",
)

private fun chartMonthsLabel(value: Long): String {
    val text = oneDecimal(value / CHART_SCALE)
    return text.removeSuffix(",0")
}

@Composable
internal fun AccountSwitchRow(account: SavingsAccount, data: ReportData<ReserveReport>, onChange: (Boolean) -> Unit) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    val name = data.refs.accountName(account.accountId) ?: "Счёт"
    val type = data.refs.accountsById[account.accountId]?.type
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .toggleable(value = account.countInSavings, role = Role.Switch, onValueChange = onChange),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = typography.bodyMedium, color = colors.onSurface)
            Text(
                withCurrencyGlyphs(accountNote(account, type, data.book.mainCurrency)),
                style = typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        Text(
            withCurrencyGlyphs(account.amount?.text(AmountSign.Auto) ?: "нет курса"),
            style = MonetaTheme.amountTypography.small.copy(fontSize = 14.sp),
            color = if (account.countInSavings) colors.onSurface else colors.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
        Switch(checked = account.countInSavings, onCheckedChange = null)
    }
}

/** «вне бюджета», «вне бюджета · 520 $ по курсу ЦБ», «вклад вне бюджета». */
private fun accountNote(account: SavingsAccount, type: AccountType?, main: CurrencyCode): String {
    val base = when (type) {
        AccountType.DEPOSIT -> "вклад вне бюджета"
        AccountType.LOAN -> "кредит"
        else -> "вне бюджета"
    }
    return if (account.balance.currency == main) {
        base
    } else {
        "$base · ${formatAmount(account.balance, AmountSign.Auto, wholeUnits = true)} по курсу ЦБ"
    }
}
