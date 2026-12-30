package app.moneta.feature.analytics.ios

import app.moneta.core.analytics.report.CapitalReport
import app.moneta.core.analytics.report.ageOfMoney
import app.moneta.core.analytics.report.capital
import app.moneta.core.analytics.report.reserve
import app.moneta.core.designsystem.chart.compactAmountLabel
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.nearAmount
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.feature.analytics.state.AnalyticsRefs
import app.moneta.feature.analytics.ui.ageChangeText
import app.moneta.feature.analytics.ui.ageDaysText
import app.moneta.feature.analytics.ui.dayText
import app.moneta.feature.analytics.ui.missingRateText
import app.moneta.feature.analytics.ui.monthsWord
import app.moneta.feature.analytics.ui.oneDecimal
import app.moneta.feature.analytics.ui.reserveChangeText
import app.moneta.feature.analytics.ui.reserveMonthsText
import app.moneta.feature.analytics.ui.text
import app.moneta.feature.analytics.ui.whole
import kotlin.math.roundToLong
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import org.koin.core.Koin

private const val WINDOW = 12

/** The chart keeps tenths of a month in whole units. */
private const val TENTHS = 10

/** The names under the first and the last month. */
private fun ends(months: List<YearMonth>): List<Pair<Int, String>> =
    listOf(0 to "${RuDates.monthShort(months.first())} ${months.first().year}", months.lastIndex to RuDates.monthShort(months.last()))

internal fun capitalPage(koin: Koin, navigator: IosAnalyticsNavigator) = ReportPage(
    koin, Unit, navigator, { book, period, _ -> book.capital(period, WINDOW) },
) { data, _, _ ->
    val report = data.report
    val points = report.points
    if (report.warnings.isNotEmpty()) +ReportItem.Note("missing", missingRateText(report.warnings.size))
    +ReportItem.Hero(
        "Все счета и долги",
        report.total.text(),
        listOf(
            "${report.changeSinceMonthStart.text(AmountSign.Explicit)} с начала ${RuDates.genitive(report.asOf.yearMonth)}",
            "${report.changeOverWindow.text(AmountSign.Explicit)} за ${points.size} ${monthsWord(points.size)}",
        ),
    )
    val values = points.map { it.total.whole() }
    +ReportItem.Card("chart", 226f) {
        LinesChart(
            values, "Капитал: ${points.first().total.text()} в начале, ${points.last().total.text()} в конце",
            labels = ends(points.map { it.month }),
            ticks = chartTicks(values.min(), values.max()),
            color = IosTheme.colors.tint,
            point = { "${dayText(points[it].date, data.today)} · ${points[it].total.text()}" },
        )
    }
    header("parts", "Из чего")
    rows(parts(report, data.refs, data.book.mainCurrency))
}

private fun parts(report: CapitalReport, refs: AnalyticsRefs, main: CurrencyCode): List<RowUi> = buildList {
    val composition = report.composition
    fun own(balance: Money) = if (balance.currency == main) null else formatAmount(balance, AmountSign.Auto)
    fun sign(symbol: String) = SignUi(symbol, CategoryColor.Graphite)
    val budget = composition.budgetAccounts
    if (budget.count > 0) add(RowUi("budget", "Счета в бюджете", budget.amount.text(), sign = sign("donut_large")))
    composition.offBudget.sortedByDescending { it.amount.amountMinor }.forEach {
        add(RowUi(it.accountId.value.toString(), refs.accountName(it.accountId) ?: "Счёт", it.amount.text(), own(it.balance), sign = sign("account_balance")))
    }
    if (composition.debts.amountMinor != 0L) add(RowUi("debts", "Долги", composition.debts.text(), sign = sign("handshake")))
    composition.loans.forEach {
        add(RowUi(it.accountId.value.toString(), refs.accountName(it.accountId) ?: "Кредит", it.amount.text(), own(it.balance), sign = sign("credit_score")))
    }
}

internal fun reservePage(koin: Koin, navigator: IosAnalyticsNavigator) = ReportPage(
    koin, Unit, navigator, { book, period, _ -> book.reserve(period, WINDOW) },
) { data, _, page ->
    val report = data.report
    val current = report.current
    val months = current.months
    if (data.book.warnings.isNotEmpty()) +ReportItem.Note("missing", missingRateText(data.book.warnings.size))
    if (months == null) {
        +ReportItem.Hero("Без доходов хватит примерно на", "—", listOf(if (current.averageExpense == null) "Нет ни одного полного месяца" else "В прошлых месяцах нет расходов"))
    } else {
        val note = if (current.isRough) "по ${current.monthsUsed} из 6 месяцев" else reserveChangeText(report.changeMonth, report.changeYear)
        +ReportItem.Hero("Без доходов хватит примерно на", (if (current.isRough) "≈\u00A0" else "") + reserveMonthsText(months), listOfNotNull(note))
    }
    val points = report.points.dropWhile { it.months == null }
    val values = points.map { point -> point.months?.let { (it * TENTHS).roundToLong() } }
    if (values.count { it != null } >= 2) {
        +ReportItem.Card("chart", 226f) {
            LinesChart(
                values, "Запас по месяцам",
                labels = ends(points.map { it.month }),
                ticks = values.filterNotNull().let { chartTicks(it.min(), it.max()) },
                format = { "${oneDecimal(it.toDouble() / TENTHS).removeSuffix(",0")} мес." },
                color = IosTheme.colors.tint,
                point = { "${dayText(points[it].date, data.today)} · ${points[it].months?.let(::reserveMonthsText) ?: "—"}" },
            )
        }
        gap("chart-gap")
    }
    rows(
        listOfNotNull(
            RowUi("savings", "Накопления", current.savings.text()),
            current.averageExpense?.let { RowUi("average", "Средний расход в месяц", nearAmount(it)) },
        ),
    )
    if (report.accounts.isEmpty()) return@ReportPage
    header("accounts", "Учитывать")
    report.accounts.forEachIndexed { index, account ->
        val loan = data.refs.accountsById[account.accountId]?.type == AccountType.LOAN
        +ReportItem.Switch(
            account.accountId.value.toString(),
            data.refs.accountName(account.accountId) ?: "Счёт",
            account.countInSavings,
            RowPlace.of(index, report.accounts.size),
            subtitle = listOfNotNull("кредит".takeIf { loan }, account.amount?.text() ?: "нет курса").joinToString(" · "),
        ) { on -> page.setCountInSavings(account.accountId, on) }
    }
}

/** Not of a month: the last twelve of them. */
internal fun agePage(koin: Koin, navigator: IosAnalyticsNavigator) = ReportPage(
    koin, Unit, navigator, { book, _, _ -> book.ageOfMoney(WINDOW) }, periods = false,
) { data, _, _ ->
    val report = data.report
    val missing = data.book.warnings.size + report.warnings.size
    if (missing > 0) +ReportItem.Note("missing", missingRateText(missing))
    val days = report.current.days
    if (days == null) {
        +ReportItem.Empty("short", "hourglass", "Пока мало трат")
        return@ReportPage
    }
    +ReportItem.Hero("Деньги лежат до траты в среднем", ageDaysText(days), listOfNotNull(report.changeMonth?.let(::ageChangeText)))
    val points = report.points.dropWhile { it.days == null }
    if (points.count { it.days != null } < 2) return@ReportPage
    +ReportItem.Card("chart", 226f) {
        LinesChart(
            points.map { it.days?.toLong() }, "Возраст денег по месяцам",
            labels = ends(points.map { it.month }),
            format = { "${compactAmountLabel(it)} дн." },
            color = IosTheme.colors.tint,
            point = { "${dayText(points[it].date, data.today)} · ${points[it].days?.let(::ageDaysText) ?: "—"}" },
        )
    }
}
