package app.moneta.feature.analytics.ui.wide

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.FlowType
import app.moneta.core.analytics.report.CategoryDelta
import app.moneta.core.analytics.report.CategoryTrend
import app.moneta.core.analytics.report.ComparisonBase
import app.moneta.core.analytics.report.EnvelopePlanFact
import app.moneta.core.analytics.report.PlanFactCell
import app.moneta.core.analytics.report.PlanFactReport
import app.moneta.core.analytics.report.RecurringPattern
import app.moneta.core.analytics.report.TopKind
import app.moneta.core.analytics.report.TopOperation
import app.moneta.core.analytics.report.TrendDirection
import app.moneta.core.analytics.report.TrendsReport
import app.moneta.core.analytics.report.category
import app.moneta.core.analytics.report.compare
import app.moneta.core.analytics.report.planFact
import app.moneta.core.analytics.report.recurring
import app.moneta.core.analytics.report.top
import app.moneta.core.analytics.report.trends
import app.moneta.core.designsystem.chart.LineSeries
import app.moneta.core.designsystem.chart.Sparkline
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.nearAmount
import app.moneta.core.designsystem.format.nearNumber
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.feature.analytics.navigation.reportViewModel
import app.moneta.feature.analytics.state.AnalyticsRefs
import app.moneta.feature.analytics.state.ReportData
import app.moneta.feature.analytics.ui.OverviewProgress
import app.moneta.feature.analytics.ui.TopParams
import app.moneta.feature.analytics.ui.baseLabel
import app.moneta.feature.analytics.ui.compareFootnote
import app.moneta.feature.analytics.ui.compareHeadline
import app.moneta.feature.analytics.ui.compareThreshold
import app.moneta.feature.analytics.ui.comparisonBaseOptions
import app.moneta.feature.analytics.ui.currentLabel
import app.moneta.feature.analytics.ui.deltaHintText
import app.moneta.feature.analytics.ui.makeRegularRoute
import app.moneta.feature.analytics.ui.matrixCell
import app.moneta.feature.analytics.ui.noBaseTexts
import app.moneta.feature.analytics.ui.noRecurringText
import app.moneta.feature.analytics.ui.notEnoughTrendsText
import app.moneta.feature.analytics.ui.number
import app.moneta.feature.analytics.ui.overspendingTitle
import app.moneta.feature.analytics.ui.patternTitle
import app.moneta.feature.analytics.ui.percentText
import app.moneta.feature.analytics.ui.recurrenceText
import app.moneta.feature.analytics.ui.signedPercentText
import app.moneta.feature.analytics.ui.text
import app.moneta.feature.analytics.ui.throughDayText
import app.moneta.feature.analytics.ui.topSummary
import app.moneta.feature.analytics.ui.trendThreshold
import app.moneta.feature.analytics.ui.whole
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import kotlin.math.abs

/** A line of a table with groups: a [title] of a group with its figure, or a [value]. */
private class Line<T : Any>(val key: String, val value: T?, val title: String = "", val total: String = "", val icon: String? = null)

private fun <T : Any> group(title: String, total: String, items: List<T>, icon: String? = null, key: (T) -> String): List<Line<T>> =
    if (items.isEmpty()) emptyList() else listOf(Line<T>("group-$title", null, title, total, icon)) + items.map { Line(key(it), it) }

/** The first column of a table with groups: the name of the group or what [content] draws. */
private fun <T : Any> nameColumn(title: String, weight: Float, content: @Composable (T) -> Unit) = GridColumn<Line<T>>(title, weight = weight) { line ->
    if (line.value != null) {
        content(line.value)
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (line.icon != null) MtIcon(line.icon, size = 18.dp, tint = MonetaTheme.colors.onSurfaceVariant)
            GridText(line.title, bold = true)
        }
    }
}

private fun <T : Any> column(title: String, width: Dp, showTotal: Boolean = false, content: @Composable (T) -> Unit) =
    GridColumn<Line<T>>(title, width, end = true) { line -> if (line.value != null) content(line.value) else if (showTotal) GridText(line.total, bold = true) }

@Composable
private fun <T : Any> LinesTable(
    lines: List<Line<T>>,
    columns: List<GridColumn<Line<T>>>,
    describe: (T) -> String,
    isOpen: (T) -> Boolean,
    onOpen: (T) -> Unit,
    rowHeight: Dp = 36.dp,
    footer: (@Composable () -> Unit)? = null,
) = ReportGrid(
    rows = lines,
    key = { it.key },
    columns = columns,
    kind = { if (it.value == null) GridRowKind.Title else GridRowKind.Row },
    description = { line -> line.value?.let(describe) ?: "${line.title} ${line.total}" },
    isOpen = { line, column -> column == null && line.value?.let(isOpen) == true },
    onOpen = { line, _ -> line.value?.let(onOpen) },
    rowHeight = rowHeight,
    footer = footer,
)

@Composable
private fun CategoryName(id: CategoryId, refs: AnalyticsRefs, note: String? = null) {
    val avatar = refs.avatar(id)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        CategoryAvatar(avatar.icon, avatar.color, size = 22.dp, iconSize = 14.dp)
        GridText(refs.categoryName(id), Modifier.weight(1f, fill = false))
        if (note != null) WideNote(note, maxLines = 1)
    }
}

@Composable
internal fun CompareTable(host: WideHost) {
    val viewModel = reportViewModel("wide-compare", ComparisonBase.PREVIOUS) { book, period, base -> book.compare(period, base) }
    val base by viewModel.params.collectAsStateWithLifecycle()
    WideReady(viewModel) { data ->
        val report = data.report
        Column(Modifier.fillMaxSize()) {
            WideFilters {
                WideTabs(comparisonBaseOptions(data.period), base.ordinal, { index -> viewModel.updateParams { ComparisonBase.entries[index] } })
                report.delta?.let {
                    WideNote("${it.current.number(AmountSign.Auto)} против ${it.base.text(AmountSign.Auto)}. ${compareHeadline(it.diff, it.ratio, report.base, data.period)}", maxLines = 1)
                }
            }
            RatePlate(data, data.book.warnings, host, Modifier.padding(start = WideSide, end = WideSide, bottom = 8.dp))
            if (!report.baseAvailable) {
                val (title, text) = noBaseTexts(report.base, data.book.historyStart, data.book.fullMonthsOfHistory)
                WideEmpty("history", title, text)
                return@Column
            }
            val foot = compareFootnote(report.base, report.clip, compareThreshold(data.book.mainCurrency))
            if (report.increased.isEmpty() && report.decreased.isEmpty()) {
                WideEmpty("balance", "Всё как обычно", foot)
                return@Column
            }
            val max = (report.increased + report.decreased).maxOf { abs(it.delta.diff.amountMinor) }.toFloat()
            fun total(list: List<CategoryDelta>) = Money(list.sumOf { it.delta.diff.amountMinor }, data.book.mainCurrency).number(AmountSign.Explicit)
            val lines = group("Больше обычного", total(report.increased), report.increased) { "up-${it.categoryId.value}" } +
                group("Меньше обычного", total(report.decreased), report.decreased) { "down-${it.categoryId.value}" }
            val muted = MonetaTheme.colors.onSurfaceVariant
            BoxWithConstraints {
                val narrow = maxWidth < 700.dp
                LinesTable(
                    lines = lines,
                    columns = listOfNotNull(
                        nameColumn("Категория", 1.4f) { CategoryName(it.categoryId, data.refs, deltaHintText(it.hint)) },
                        column(baseLabel(report.base, report.clip), 118.dp) { GridText(it.delta.base.number(AmountSign.Auto), color = muted) },
                        column(currentLabel(report.clip), 118.dp) { GridText(it.delta.current.number(AmountSign.Auto)) },
                        GridColumn<Line<CategoryDelta>>("", weight = 1f) { line -> line.value?.let { DivergingBar(it.delta.diff.amountMinor / max) } }.takeIf { !narrow },
                        column("Разница", 92.dp, showTotal = true) { GridText(it.delta.diff.number(AmountSign.Explicit), bold = true) },
                    ),
                    describe = { "${data.refs.categoryName(it.categoryId)}: ${it.delta.diff.text(AmountSign.Explicit)}" },
                    isOpen = { host.shown == CardItem.Category(it.categoryId) },
                    onOpen = { host.show(CardItem.Category(it.categoryId)) },
                    footer = { WideNote(foot) },
                )
            }
        }
    }
}

/** [fraction] −1…1 of the half: more goes to the right of the middle, less — to the left. */
@Composable
private fun DivergingBar(fraction: Float) {
    val colors = MonetaTheme.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            if (fraction < 0) Box(Modifier.fillMaxWidth(-fraction).height(8.dp).background(colors.outline))
        }
        Box(Modifier.size(1.dp, 14.dp).background(colors.outlineVariant))
        Box(Modifier.weight(1f)) {
            if (fraction > 0) Box(Modifier.fillMaxWidth(fraction).height(8.dp).background(MonetaTheme.extendedColors.chartExpense))
        }
    }
}

private class TrendsData(val report: TrendsReport, val flat: List<CategoryTrend>)

private fun trendsData(book: AnalyticsBook): TrendsData {
    val now = AnalyticsPeriod.Month(book.today.yearMonth)
    val report = book.trends(now)
    val flat = (report as? TrendsReport.Ready)?.withoutTrend.orEmpty().mapNotNull { book.category(it, now).trend }
    return TrendsData(report, flat.sortedByDescending { it.average.amountMinor })
}

@Composable
internal fun TrendsTable(host: WideHost) {
    val viewModel = reportViewModel("wide-trends", Unit) { book, _, _ -> trendsData(book) }
    WideReady(viewModel) { data ->
        val report = data.report.report
        if (report is TrendsReport.NotEnoughHistory) {
            val now = AnalyticsPeriod.Month(data.today.yearMonth)
            WideEmpty("trending_up", "Мало истории для трендов", notEnoughTrendsText(report.fullMonths, report.required, now, data.today)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    OverviewProgress(report.fullMonths.toFloat() / report.required, Modifier.width(200.dp))
                    WideButton("Сравнить с прошлым месяцем", { host.openReport(WideReport.Compare) }, style = WideButtonStyle.Outlined)
                }
            }
            return@WideReady
        }
        report as TrendsReport.Ready
        val last = report.window.last()
        val muted = MonetaTheme.colors.onSurfaceVariant
        val key = { trend: CategoryTrend -> trend.categoryId.value.toString() }
        Column(Modifier.fillMaxSize()) {
            RatePlate(data, data.book.warnings, host, Modifier.padding(start = WideSide, end = WideSide, bottom = 8.dp))
            WideNote(
                "По полным месяцам: ${RuDates.range(report.window.first(), last)}. Растёт — расход рос минимум в четырёх месяцах из пяти.",
                Modifier.padding(start = WideSide, end = WideSide, bottom = 6.dp),
            )
            LinesTable(
                lines = group("Стабильно растут · ${report.rising.size}", "", report.rising, "trending_up", key) +
                    group("Стабильно падают · ${report.falling.size}", "", report.falling, "trending_down", key) +
                    group("Без явного тренда · ${data.report.flat.size}", "", data.report.flat, "trending_flat", key),
                columns = listOf(
                    nameColumn("Категория", 1f) { CategoryName(it.categoryId, data.refs) },
                    GridColumn("Полгода", 130.dp) { line -> line.value?.let { TrendLineCell(it) } },
                    column("В среднем", 96.dp) { GridText(nearNumber(it.average), color = muted) },
                    column("За месяц", 96.dp) { GridText(nearNumber(it.slopePerMonth, AmountSign.Explicit), bold = true) },
                    column("К среднему", 84.dp) { GridText(signedPercentText(it.slopeToAverage), color = muted) },
                ),
                describe = { "${data.refs.categoryName(it.categoryId)}: ${nearAmount(it.slopePerMonth, AmountSign.Explicit)} за месяц" },
                isOpen = { host.shown == CardItem.Category(it.categoryId, last) },
                onOpen = { host.show(CardItem.Category(it.categoryId, last)) },
                rowHeight = 42.dp,
                footer = { WideNote("Категории меньше ${trendThreshold(data.book.mainCurrency).text()} в месяц не показаны.") },
            )
        }
    }
}

@Composable
private fun TrendLineCell(trend: CategoryTrend) {
    val color = if (trend.direction == TrendDirection.NONE) MonetaTheme.colors.outline else MonetaTheme.extendedColors.chartExpense
    Sparkline(
        listOf(LineSeries(trend.series.map { it.amount.whole() }, color, width = 2.dp)),
        Modifier.width(120.dp).height(28.dp),
        dotIndex = trend.series.lastIndex,
    )
}

private const val PLAN_MONTHS = 4

@Composable
internal fun PlanFactTable(host: WideHost) {
    val viewModel = reportViewModel("wide-plan-fact", Unit) { book, period, _ ->
        book.planFact(AnalyticsPeriod.Month(windowEnd(period.lastMonth, book.today.yearMonth, PLAN_MONTHS)))
    }
    WideReady(viewModel) { data ->
        val report = data.report
        if (report !is PlanFactReport.Ready) {
            WideEmpty("account_balance_wallet", "Бюджет ещё не начат", "План и факт появятся, когда в разделе «Бюджет» деньги будут разложены по конвертам.")
            return@WideReady
        }
        val refs = data.refs
        val (stable, rest) = report.envelopes.partition { it.isStableOverspending }
        val key = { envelope: EnvelopePlanFact -> envelope.categoryId.value.toString() }
        val title = if (stable.isEmpty()) "" else overspendingTitle(stable.map { it.overspentMonths }, report.months.size)
        val lines = if (stable.isEmpty()) rest.map { Line(key(it), it) } else group(title, "", stable, "error", key) + group("Остальные конверты", "", rest, null, key)
        fun itemOf(envelope: EnvelopePlanFact, month: YearMonth) = CardItem.Category(envelope.categoryId, month, ownOnly = true)
        Column(Modifier.fillMaxSize()) {
            RatePlate(data, data.book.warnings, host, Modifier.padding(start = WideSide, end = WideSide, bottom = 8.dp))
            val partial = report.totals.lastOrNull()?.takeIf { it.isPartial }?.let { " ${RuDates.monthName(it.month, it.month.year)} — ${throughDayText(data.today)}." }.orEmpty()
            WideNote("Какую часть распределённого потратили. Больше 100 % — перерасход.$partial", Modifier.padding(start = WideSide, end = WideSide, bottom = 6.dp))
            if (lines.isEmpty()) {
                WideEmpty("fact_check", "Сравнивать пока нечего", "За эти месяцы в конвертах не было ни денег, ни трат.")
                return@Column
            }
            val columns = listOf(nameColumn<EnvelopePlanFact>("Конверт", 1.8f) { CategoryName(it.categoryId, refs) }) +
                report.months.mapIndexed { index, month ->
                    GridColumn(monthColumnTitle(month, data.today), weight = 1f, end = true, opens = true, strong = month == data.period.lastMonth) { line ->
                        line.value?.let { PlanCell(it.cells[index]) }
                    }
                }
            val home = report.months.indexOf(data.period.lastMonth).takeIf { it >= 0 }?.plus(1)
            ReportGrid(
                rows = lines,
                key = { it.key },
                columns = columns,
                kind = { if (it.value == null) GridRowKind.Title else GridRowKind.Row },
                description = { line ->
                    line.value?.let { envelope ->
                        "${refs.categoryName(envelope.categoryId)}: " +
                            envelope.cells.joinToString(", ") { "${RuDates.nominative(it.month)} ${matrixCell(it)?.text ?: "не распределено"}" }
                    } ?: line.title
                },
                isOpen = { line, column -> column != null && line.value != null && host.shown == itemOf(line.value, report.months[column - 1]) },
                onOpen = { line, column -> line.value?.let { host.show(itemOf(it, report.months[(column ?: home ?: report.months.size) - 1])) } },
                rowHeight = 30.dp,
                homeColumn = home,
                footer = {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GridText("Всего", Modifier.weight(1.8f), bold = true)
                        report.totals.forEach { Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { PlanCell(it, bold = true) } }
                    }
                },
            )
        }
    }
}

@Composable
private fun PlanCell(cell: PlanFactCell, bold: Boolean = false) {
    val shown = matrixCell(cell)
    val colors = MonetaTheme.colors
    when {
        shown != null -> GridText(shown.text, color = if (shown.over) MonetaTheme.extendedColors.budgetOver else colors.onSurface, bold = bold || shown.over)
        // Spent from an envelope nobody filled: there is no share of nothing, but it is not an empty month either.
        cell.spent.amountMinor > 0 -> GridText("${cell.spent.number()} без плана", color = colors.onSurfaceVariant)
        else -> GridText("—", color = colors.onSurfaceVariant)
    }
}

@Composable
internal fun RecurringTable(host: WideHost) {
    val viewModel = reportViewModel("wide-recurring", Unit) { book, _, _ -> book.recurring() }
    WideReady(viewModel) { data ->
        val report = data.report
        if (report.patterns.isEmpty() && report.hidden.isEmpty()) {
            WideEmpty("event_repeat", "Пока не видно повторов", noRecurringText(data.book.fullMonthsOfHistory))
            return@WideReady
        }
        val hidden = report.hidden.map { it.key }.toSet()
        fun annual(list: List<RecurringPattern>) = Money(list.sumOf { it.annualCost?.amountMinor ?: 0L }, data.book.mainCurrency).text() + " в год"
        val key = { pattern: RecurringPattern -> pattern.occurrences.first().operationId.value.toString() }
        val (regular, fresh) = report.patterns.partition { it.isRegular }
        val lines = group("Не заведены регулярными", annual(fresh), fresh, null, key) +
            group("Уже регулярные", annual(regular), regular, null, key) +
            group("Скрытые", "", report.hidden, null, key)
        Column(Modifier.fillMaxSize()) {
            WideNote(
                "Нашли по платежам, которые повторяются через равные промежутки с близкой суммой.",
                Modifier.padding(start = WideSide, end = WideSide, bottom = 6.dp),
            )
            BoxWithConstraints {
                val wide = maxWidth > 820.dp
                val muted = MonetaTheme.colors.onSurfaceVariant
                LinesTable(
                    lines = lines,
                    columns = listOfNotNull(
                        nameColumn("Платёж", 1f) { pattern ->
                            val avatar = data.refs.avatar(pattern.categoryId)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                CategoryAvatar(avatar.icon, avatar.color, size = 24.dp, iconSize = 15.dp)
                                GridText(patternTitle(pattern, data.refs))
                            }
                        },
                        GridColumn("Как часто", 110.dp) { line -> line.value?.let { GridText(recurrenceText(it.period), color = muted) } },
                        column("Сейчас", 104.dp) { pattern ->
                            val about = if (pattern.amountVaries) "≈ " else ""
                            GridText(about + formatAmount(if (pattern.amountVaries) pattern.typicalAmount else pattern.lastAmount, AmountSign.None, wholeUnits = pattern.amountVaries))
                        },
                        column("В год", 130.dp, showTotal = true) { GridText(it.annualCost?.let { cost -> nearAmount(cost) } ?: "нет курса", color = muted) },
                        column<RecurringPattern>("Подорожал", 86.dp) { GridText(it.priceChange?.let { change -> signedPercentText(change.ratio) }.orEmpty(), bold = true) }
                            .takeIf { wide },
                        column<RecurringPattern>("", 218.dp) { pattern ->
                            val isHidden = pattern.key in hidden
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (!pattern.isRegular && !isHidden) {
                                    WideButton("В регулярные", { host.open(makeRegularRoute(pattern)) }, padding = 10.dp, style = WideButtonStyle.Outlined)
                                }
                                WideButton(if (isHidden) "Вернуть" else "Скрыть", { host.setHidden(pattern, !isHidden) }, padding = 10.dp, style = WideButtonStyle.Text)
                            }
                        }.takeIf { wide },
                    ),
                    describe = { "${patternTitle(it, data.refs)}, ${recurrenceText(it.period)}" },
                    isOpen = { host.shown == CardItem.Pattern(it) },
                    onOpen = { host.show(CardItem.Pattern(it)) },
                    rowHeight = 40.dp,
                )
            }
        }
    }
}

private const val TOP_ROWS = 20

@Composable
internal fun TopTable(host: WideHost) {
    val viewModel = reportViewModel("wide-top", TopParams()) { book, period, params -> book.top(period, params.kind, params.excludeRecurring, TOP_ROWS) }
    val params by viewModel.params.collectAsStateWithLifecycle()
    WideReady(viewModel) { data ->
        val report = data.report
        Column(Modifier.fillMaxSize()) {
            WideFilters {
                WideTabs(listOf("Расходы", "Доходы"), params.kind.ordinal, { index -> viewModel.updateParams { it.copy(kind = TopKind.entries[index]) } })
                MtFilterChip("Без регулярных", params.excludeRecurring, { viewModel.updateParams { it.copy(excludeRecurring = !it.excludeRecurring) } }, leadingIcon = "event_repeat")
                if (report.rows.isNotEmpty()) WideNote(topSummary(report, params, data.period, TOP_ROWS), maxLines = 1)
            }
            RatePlate(data, data.book.warnings, host, Modifier.padding(start = WideSide, end = WideSide, bottom = 8.dp))
            if (report.rows.isEmpty()) {
                WideEmpty(
                    "format_list_numbered",
                    if (params.kind == TopKind.INCOMES) "Доходов за период нет" else "Расходов за период нет",
                    if (params.excludeRecurring) "Без регулярных операций список пуст." else "Здесь появятся самые крупные операции периода.",
                )
                return@Column
            }
            val muted = MonetaTheme.colors.onSurfaceVariant
            ReportGrid(
                rows = report.rows,
                key = { it.flow.operationId.value.toString() },
                columns = listOf(
                    GridColumn("", 24.dp) { GridText("${it.rank}", color = muted) },
                    GridColumn("Дата", 56.dp) { GridText(RuDates.dayMonthShort(it.flow.date), color = muted) },
                    GridColumn("Получатель", weight = 1.2f) { TopName(it, data) },
                    GridColumn("Категория", weight = 1.2f) { CategoryName(it.flow.categoryId, data.refs) },
                    GridColumn("Сумма", 130.dp, end = true) { row ->
                        val income = row.flow.type == FlowType.INCOME
                        GridText(
                            row.flow.amount.text(if (income) AmountSign.Plus else AmountSign.Minus),
                            color = if (income) MonetaTheme.extendedColors.amountIncome else MonetaTheme.colors.onSurface,
                            bold = true,
                        )
                    },
                    GridColumn("Доля", 50.dp, end = true) { GridText(it.share?.let(::percentText).orEmpty(), color = muted) },
                ),
                description = { "${it.rank}. ${flowTitle(it.flow, data.refs)}, ${it.flow.amount.text()}" },
                isOpen = { row, column -> column == null && (host.shown as? CardItem.Operation)?.id == row.flow.operationId.value.toString() },
                onOpen = { row, _ -> host.openOperation(row.flow.operationId.value.toString()) },
                opensByArrows = false,
            )
        }
    }
}

@Composable
private fun TopName(row: TopOperation, data: ReportData<*>) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        val refs = data.refs
        val name = refs.payeeName(row.flow.payeeId) ?: row.flow.comment?.takeIf { it.isNotBlank() } ?: refs.accountName(row.flow.accountId).orEmpty()
        GridText(name, Modifier.weight(1f, fill = false))
        if (row.flow.recurring != null) MtIcon("event_repeat", size = 16.dp, tint = MonetaTheme.extendedColors.planned, contentDescription = "регулярная")
    }
}
