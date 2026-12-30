package app.moneta.feature.analytics.ui.wide

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.report.AccountPart
import app.moneta.core.analytics.report.CapitalComposition
import app.moneta.core.analytics.report.CapitalPoint
import app.moneta.core.analytics.report.CapitalReport
import app.moneta.core.analytics.report.CategoryMonths
import app.moneta.core.analytics.report.MonthAmount
import app.moneta.core.analytics.report.PayeeShare
import app.moneta.core.analytics.report.TopKind
import app.moneta.core.analytics.report.capital
import app.moneta.core.analytics.report.categoryMonths
import app.moneta.core.analytics.report.incomeExpense
import app.moneta.core.analytics.report.payees
import app.moneta.core.designsystem.chart.AxisLabel
import app.moneta.core.designsystem.chart.LineChart
import app.moneta.core.designsystem.chart.LineSeries
import app.moneta.core.designsystem.chart.ScrubTooltip
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.WideIconButton
import app.moneta.core.designsystem.component.WideSize
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.nearNumber
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.money.Money
import app.moneta.feature.analytics.navigation.reportViewModel
import app.moneta.feature.analytics.state.AnalyticsRefs
import app.moneta.feature.analytics.ui.monthsWord
import app.moneta.feature.analytics.ui.number
import app.moneta.feature.analytics.ui.payeeName
import app.moneta.feature.analytics.ui.payeesCoverageText
import app.moneta.feature.analytics.ui.savingsRateText
import app.moneta.feature.analytics.ui.shiftedBy
import app.moneta.feature.analytics.ui.text
import app.moneta.feature.analytics.ui.toDeltaValue
import app.moneta.feature.analytics.ui.whole
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import kotlin.math.abs

private const val TABLE_MONTHS = 6
private const val YEAR_MONTHS = 12

/** The [count] months ending with [last]. */
internal fun lastMonths(last: YearMonth, count: Int): List<YearMonth> = List(count) { last.shiftedBy(it - count + 1) }

/** How strongly a month dearer than usual is coloured: 0 — not at all, 4 — most. */
internal fun heatStep(ratio: Double?): Int = when {
    ratio == null -> 0
    ratio > 2.2 -> 4
    ratio > 1.6 -> 3
    ratio > 1.25 -> 2
    ratio > 1.08 -> 1
    else -> 0
}

/** A line of the table: [parent] — a category with its subcategories under it. */
private class CategoryRow(val months: CategoryMonths, val parent: Boolean, val child: Boolean) {
    val key = "${months.categoryId.value}${if (months.isParentItself) "-own" else ""}"
}

@Composable
internal fun CategoryMonthsTable(host: WideHost) {
    val viewModel = reportViewModel("wide-categories", Unit) { book, period, _ ->
        book.categoryMonths(windowEnd(period.lastMonth, book.today.yearMonth, TABLE_MONTHS), TABLE_MONTHS)
    }
    var closed by rememberSaveable { mutableStateOf(listOf<String>()) }
    WideReady(viewModel) { data ->
        val report = data.report
        val refs = data.refs
        val rows = report.rows.flatMap { top ->
            val parent = CategoryRow(top, parent = top.children.isNotEmpty(), child = false)
            if (!parent.parent || parent.key in closed) listOf(parent) else listOf(parent) + top.children.map { CategoryRow(it, parent = false, child = true) }
        }
        fun itemOf(row: CategoryRow, month: YearMonth) = CardItem.Category(row.months.categoryId, month, ownOnly = row.months.isParentItself)
        fun nameOf(row: CategoryRow) = if (row.months.isParentItself) "Без подкатегории" else refs.categoryName(row.months.categoryId)
        val current = data.period.lastMonth
        Column(Modifier.fillMaxSize()) {
            RatePlate(data, data.book.warnings, host, Modifier.padding(start = WideSide, end = WideSide, bottom = 8.dp))
            WideNote(
                "Цветом отмечены месяцы дороже обычного: чем насыщеннее, тем сильнее. Щелчок по сумме открывает операции.",
                Modifier.padding(start = WideSide, end = WideSide, bottom = 6.dp),
            )
            if (rows.isEmpty()) {
                WideEmpty("category", "Расходов пока нет", "Здесь появятся категории и сколько на них ушло в каждом месяце.")
                return@Column
            }
            BoxWithConstraints {
                val withAverage = maxWidth >= 760.dp
                val columns = listOf(
                    GridColumn<CategoryRow>("Категория", weight = 1.9f) { row ->
                        Row(
                            Modifier.padding(start = if (row.child) 30.dp else 0.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (row.parent) {
                                val isClosed = row.key in closed
                                WideIconButton(
                                    if (isClosed) "chevron_right" else "expand_more",
                                    if (isClosed) "Показать подкатегории" else "Свернуть",
                                    { closed = if (isClosed) closed - row.key else closed + row.key },
                                )
                            } else {
                                val avatar = refs.avatar(row.months.categoryId)
                                CategoryAvatar(avatar.icon, avatar.color, size = 20.dp, iconSize = 13.dp)
                            }
                            GridText(nameOf(row), bold = row.parent)
                        }
                    },
                ) + report.months.mapIndexed { index, month ->
                    GridColumn(monthColumnTitle(month, data.today), weight = 1f, end = true, opens = true, strong = month == current) { row ->
                        MonthCell(row.months, row.months.cells[index], heat = !row.parent || row.key in closed, bold = row.parent)
                    }
                } + listOfNotNull(
                    GridColumn<CategoryRow>("в среднем", weight = 1f, end = true) { row ->
                        GridText(row.months.average?.let { nearNumber(it) } ?: "—", color = MonetaTheme.colors.onSurfaceVariant)
                    }.takeIf { withAverage },
                )
                ReportGrid(
                    rows = rows,
                    key = { it.key },
                    columns = columns,
                    kind = { if (it.parent) GridRowKind.Group else GridRowKind.Row },
                    description = { row -> "${nameOf(row)}: " + row.months.cells.joinToString(", ") { "${RuDates.nominative(it.month)} ${it.amount.text()}" } },
                    isOpen = { row, column -> column != null && host.shown == itemOf(row, report.months[column - 1]) },
                    onOpen = { row, column ->
                        val month = if (column != null) report.months[column - 1] else current.takeIf { it in report.months } ?: report.months.last()
                        host.show(itemOf(row, month))
                    },
                    rowHeight = 30.dp,
                    homeColumn = report.months.indexOf(current).takeIf { it >= 0 }?.plus(1),
                    footer = { TotalsRow(columns, report.totals, withAverage) },
                )
            }
        }
    }
}

@Composable
private fun MonthCell(row: CategoryMonths, cell: MonthAmount, heat: Boolean, bold: Boolean) {
    val extended = MonetaTheme.extendedColors
    val step = if (heat) heatStep(row.ratio(cell)) else 0
    val colors = MonetaTheme.colors
    Box(
        Modifier.fillMaxSize().background(if (step == 0) Color.Transparent else extended.chartHeat[step - 1]).padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        if (cell.amount.amountMinor == 0L) {
            GridText("·", color = colors.onSurfaceVariant)
        } else {
            GridText(cell.amount.number(AmountSign.Auto), bold = bold, color = if (step == 4) extended.onChartStrong else colors.onSurface)
        }
    }
}

@Composable
private fun TotalsRow(columns: List<GridColumn<CategoryRow>>, totals: List<MonthAmount>, withAverage: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GridText("Всего", Modifier.weight(columns.first().weight), bold = true)
        totals.forEach { total ->
            Box(Modifier.weight(1f).padding(horizontal = 6.dp), contentAlignment = Alignment.CenterEnd) { GridText(total.amount.number(AmountSign.Auto), bold = true) }
        }
        if (withAverage) Box(Modifier.weight(1f))
    }
}

@Composable
private fun chartHeight(): Dp = if (LocalWindowLayout.current.size == WideSize.ExtraLarge) 300.dp else 240.dp

@Composable
internal fun IncomeExpenseTable(host: WideHost) {
    val viewModel = reportViewModel("wide-income-expense", Unit) { book, period, _ ->
        book.incomeExpense(AnalyticsPeriod.Month(windowEnd(period.lastMonth, book.today.yearMonth, YEAR_MONTHS)), YEAR_MONTHS)
    }
    WideReady(viewModel) { data ->
        val first = data.report.firstMonth
        val months = data.report.months.filter { first == null || it.month >= first }
        if (months.isEmpty()) {
            WideEmpty("bar_chart", "Операций пока нет", "Здесь появятся доходы и расходы по месяцам.")
            return@WideReady
        }
        WideScroll {
            RatePlate(data, data.book.warnings, host)
            WideCard("По месяцам", note = "щелчок по месяцу выбирает его") { IncomeExpenseBars(months, data.period, chartHeight(), host) }
            WideCard(null) {
                val number = 100.dp
                val muted = MonetaTheme.colors.onSurfaceVariant
                PlainTable(
                    rows = months.asReversed(),
                    columns = listOf(
                        GridColumn("Месяц", weight = 1f) { GridText(chartMonthTitle(it)) },
                        GridColumn("Доходы", number, end = true) { GridText(it.values.income.number(), color = MonetaTheme.extendedColors.amountIncome) },
                        GridColumn("Расходы", number, end = true) { GridText(it.values.expense.number(AmountSign.Auto)) },
                        GridColumn("Сбережения", number, end = true) { month ->
                            GridText(
                                month.values.savings.number(AmountSign.Explicit),
                                color = if (month.values.savings.amountMinor < 0) MonetaTheme.colors.error else MonetaTheme.colors.onSurface,
                            )
                        },
                        GridColumn("Норма", 60.dp, end = true) { GridText(it.values.savingsRate?.let(::savingsRateText) ?: "—") },
                        GridColumn("В накопления", number, end = true) { GridText(it.values.savingsTransfers.number(AmountSign.Auto), color = muted) },
                    ),
                    isOpen = { data.period == AnalyticsPeriod.Month(it.month) },
                    onClick = { host.setPeriod(AnalyticsPeriod.Month(it.month)) },
                )
                val average = data.report.averageSavingsRate?.let { " В среднем за полные месяцы — ${savingsRateText(it)}." }.orEmpty()
                WideNote(
                    "Сбережения — доходы минус расходы, норма — их доля в доходах.$average Переводы в накопления расходом не считаются.",
                    Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
internal fun PayeesTable(host: WideHost) {
    val viewModel = reportViewModel("wide-payees", TopKind.EXPENSES) { book, period, kind -> book.payees(period, kind) }
    val kind by viewModel.params.collectAsStateWithLifecycle()
    WideReady(viewModel) { data ->
        val report = data.report
        Column(Modifier.fillMaxSize()) {
            WideFilters {
                WideTabs(listOf("Расходы", "Доходы"), kind.ordinal, { index -> viewModel.updateParams { TopKind.entries[index] } })
                WideNote(if (report.operationCount > 0) payeesCoverageText(report) else "", maxLines = 1)
            }
            RatePlate(data, data.book.warnings, host, Modifier.padding(start = WideSide, end = WideSide, bottom = 8.dp))
            if (report.rows.isEmpty()) {
                WideEmpty("storefront", if (kind == TopKind.INCOMES) "Доходов за период нет" else "Расходов за период нет", "Здесь появятся получатели операций периода.")
                return@Column
            }
            val max = report.rows.maxOf { it.amount.amountMinor }.coerceAtLeast(1).toFloat()
            BoxWithConstraints {
                val narrow = maxWidth < 720.dp
                val number = 96.dp
                val columns = listOfNotNull<GridColumn<PayeeShare>>(
                    GridColumn("Получатель", weight = 1.4f) { GridText(payeeName(it.payeeId, data.refs)) },
                    GridColumn<PayeeShare>("", weight = 1f) { row -> if (row.amount.amountMinor > 0) ShareStrip(row.amount.amountMinor / max, kindColor(kind)) }.takeIf { !narrow },
                    GridColumn("Операций", 70.dp, end = true) { row ->
                        GridText(if (row.operationCount == 0) "возврат" else "${row.operationCount}", color = MonetaTheme.colors.onSurfaceVariant)
                    },
                    GridColumn(if (kind == TopKind.INCOMES) "Получено" else "Потрачено", number, end = true) { GridText(it.amount.number(AmountSign.Auto), bold = true) },
                    GridColumn<PayeeShare>("Средний чек", number, end = true) { row ->
                        GridText(row.averageTicket?.let { nearNumber(it) } ?: "—", color = MonetaTheme.colors.onSurfaceVariant)
                    }.takeIf { !narrow },
                    GridColumn<PayeeShare>(previousTitle(data.period), number, end = true) { row ->
                        GridText(changeText(row.delta?.toDeltaValue()), color = MonetaTheme.colors.onSurfaceVariant)
                    }.takeIf { report.baseAvailable },
                )
                ReportGrid(
                    rows = report.rows,
                    key = { "payee-${it.payeeId?.value}" },
                    columns = columns,
                    description = { "${payeeName(it.payeeId, data.refs)}: ${it.amount.text()}" },
                    isOpen = { row, column -> column == null && host.shown == CardItem.Payee(row.payeeId, kind) },
                    onOpen = { row, _ -> host.show(CardItem.Payee(row.payeeId, kind)) },
                )
            }
        }
    }
}

/** «К октябрю», «К прошлому периоду». */
private fun previousTitle(period: AnalyticsPeriod): String =
    if (period is AnalyticsPeriod.Month) "К ${RuDates.monthShort(period.month.shiftedBy(-1))}" else "К прошлому"

private class CapitalData(val report: CapitalReport, val parts: List<Pair<CapitalPoint, CapitalComposition>>)

private class CapitalRow(val name: String, val bold: Boolean = false, val amount: (Int) -> Money?)

@Composable
internal fun CapitalTable(host: WideHost) {
    val viewModel = reportViewModel("wide-capital", Unit) { book, _, _ ->
        val report = book.capital(AnalyticsPeriod.Month(book.today.yearMonth), YEAR_MONTHS)
        CapitalData(report, report.points.takeLast(TABLE_MONTHS).map { it to book.capital(AnalyticsPeriod.Month(it.month), 1).composition })
    }
    WideReady(viewModel) { data ->
        val report = data.report.report
        val points = report.points
        WideScroll {
            RatePlate(data, report.warnings, host)
            WideCard("Все счета и долги сейчас") {
                WideFigure(report.total.text(AmountSign.Auto))
                WideNote(
                    "${report.changeSinceMonthStart.text(AmountSign.Explicit)} с начала ${RuDates.genitive(report.asOf.yearMonth)}, " +
                        "${report.changeOverWindow.text(AmountSign.Explicit)} за ${points.size} ${monthsWord(points.size)}",
                    Modifier.padding(bottom = 8.dp),
                )
                val values = points.map { it.total.whole() }
                val pad = maxOf((values.max() - values.min()) / 8, 1L)
                fun lines(index: Int) = listOf(points[index].total.text(AmountSign.Auto), "${points[index].change.text(AmountSign.Explicit)} за месяц")
                fun title(index: Int) = "${RuDates.dayMonth(points[index].date)} ${points[index].date.year}"
                LineChart(
                    series = listOf(LineSeries(values, MonetaTheme.colors.primary, fill = true)),
                    contentDescription = "Капитал по месяцам: от ${points.first().total.text(AmountSign.Auto)} до ${points.last().total.text(AmountSign.Auto)}",
                    xLabels = points.indices.map { AxisLabel(it, RuDates.monthShort(points[it].month)) },
                    height = chartHeight(),
                    todayIndex = points.lastIndex,
                    yMin = if (values.min() >= 0) maxOf(0L, values.min() - pad) else values.min() - pad,
                    tooltip = { index -> ScrubTooltip(title(index), lines(index)) },
                    pointDescription = { index -> (listOf(title(index)) + lines(index)).joinToString(", ") },
                )
            }
            WideCard("Из чего", note = "валюта — по курсу на конец месяца") {
                val parts = data.report.parts
                val rows = capitalRows(parts, data.refs)
                PlainTable(
                    rows = rows,
                    columns = listOf(GridColumn<CapitalRow>("", weight = 1.4f) { GridText(it.name, bold = it.bold) }) +
                        parts.mapIndexed { index, (point, _) ->
                            GridColumn(monthColumnTitle(point.month, data.today), weight = 1f, end = true) { row ->
                                GridText(row.amount(index)?.number(AmountSign.Auto) ?: "—", bold = row.bold)
                            }
                        },
                )
            }
        }
    }
}

/** Budget money in one line, every account outside the budget and every loan in its own, the debts and the sum. */
private fun capitalRows(parts: List<Pair<CapitalPoint, CapitalComposition>>, refs: AnalyticsRefs): List<CapitalRow> = buildList {
    fun accounts(of: (CapitalComposition) -> List<AccountPart>) {
        val byMonth = parts.map { (_, composition) -> of(composition).associateBy { it.accountId } }
        byMonth.flatMap { it.keys }.distinct()
            .sortedByDescending { id -> abs(byMonth.last()[id]?.amount?.amountMinor ?: 0L) }
            .forEach { id -> add(CapitalRow(refs.accountName(id) ?: "Счёт") { index -> byMonth[index][id]?.amount }) }
    }
    add(CapitalRow("Деньги бюджета") { parts[it].second.budgetAccounts.amount })
    accounts { it.offBudget }
    if (parts.any { it.second.debts.amountMinor != 0L }) add(CapitalRow("Долги: мне минус мои") { parts[it].second.debts })
    accounts { it.loans }
    add(CapitalRow("Всего", bold = true) { parts[it].first.total })
}
