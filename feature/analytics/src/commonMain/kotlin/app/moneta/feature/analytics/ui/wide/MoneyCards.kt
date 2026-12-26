package app.moneta.feature.analytics.ui.wide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.AnalyticsWarning
import app.moneta.core.analytics.report.CategoryDelta
import app.moneta.core.analytics.report.CategoryShare
import app.moneta.core.analytics.report.ComparisonBase
import app.moneta.core.analytics.report.ReserveReport
import app.moneta.core.analytics.report.TopOperation
import app.moneta.core.analytics.report.ageOfMoney
import app.moneta.core.analytics.report.categories
import app.moneta.core.analytics.report.compare
import app.moneta.core.analytics.report.periodReview
import app.moneta.core.analytics.report.reserve
import app.moneta.core.analytics.report.top
import app.moneta.core.designsystem.component.DeltaValue
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.money.Money
import app.moneta.feature.analytics.navigation.reportViewModel
import app.moneta.feature.analytics.state.ReportData
import app.moneta.feature.analytics.state.label
import app.moneta.feature.analytics.ui.AccountSwitchRow
import app.moneta.feature.analytics.ui.AgeChart
import app.moneta.feature.analytics.ui.AgeHead
import app.moneta.feature.analytics.ui.HowItCounts
import app.moneta.feature.analytics.ui.ReserveChart
import app.moneta.feature.analytics.ui.ReserveFormula
import app.moneta.feature.analytics.ui.ReserveHead
import app.moneta.feature.analytics.ui.ReviewSlide
import app.moneta.feature.analytics.ui.number
import app.moneta.feature.analytics.ui.reviewPeriod
import app.moneta.feature.analytics.ui.reviewSlides
import app.moneta.feature.analytics.ui.text
import kotlinx.datetime.yearMonth

private const val YEAR_MONTHS = 12

private class ReviewCardsData(
    val period: AnalyticsPeriod,
    val slides: List<ReviewSlide>,
    val largest: List<CategoryShare>,
    val changes: List<CategoryDelta>,
    val biggest: List<TopOperation>,
)

private fun reviewCards(book: AnalyticsBook, tabPeriod: AnalyticsPeriod): ReviewCardsData {
    val period = reviewPeriod(tabPeriod, book.today)
    val compare = book.compare(period, ComparisonBase.PREVIOUS)
    return ReviewCardsData(
        period = period,
        slides = reviewSlides(book.periodReview(period), book.today),
        largest = book.categories(period).rows.filter { it.amount.amountMinor > 0 }.take(5),
        changes = compare.increased.take(2) + compare.decreased.take(2),
        // Money put aside is not a purchase: the phone's «Крупнейшая трата» leaves it out too.
        biggest = book.top(period, limit = 10).rows.filterNot { it.flow.isSavingsTransfer }.take(3),
    )
}

/** All the slides of the phone's «Итоги» at once. */
@Composable
internal fun ReviewCards(host: WideHost) {
    val viewModel = reportViewModel("wide-review", Unit) { book, period, _ -> reviewCards(book, period) }
    WideReady(viewModel) { data ->
        val review = data.report
        Column(Modifier.fillMaxSize()) {
            WideFilters {
                WideTabs(listOf("Месяц", "Год"), if (review.period is AnalyticsPeriod.Year) 1 else 0, { index ->
                    val last = minOf(data.period.lastMonth, data.today.yearMonth)
                    host.setPeriod(if (index == 0) AnalyticsPeriod.Month(last) else AnalyticsPeriod.Year(last.year))
                })
                if (review.period != data.period) WideNote(review.period.label())
            }
            val empty = review.slides.filterIsInstance<ReviewSlide.Empty>().firstOrNull()
            if (empty != null) {
                WideEmpty("auto_awesome", empty.text, "Выберите другой месяц стрелками у названия или клавишами [ и ].")
                return@Column
            }
            val cards = reviewCardList(data, host)
            WideScroll {
                RatePlate(data, data.book.warnings, host)
                BoxWithConstraints {
                    val count = if (maxWidth > 1000.dp) 3 else 2
                    Column(verticalArrangement = Arrangement.spacedBy(CardGap)) {
                        cards.chunked(count).forEach { line ->
                            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(CardGap)) {
                                line.forEach { card -> Box(Modifier.weight(1f)) { card(Modifier.fillMaxHeight()) } }
                                repeat(count - line.size) { Box(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun reviewCardList(data: ReportData<ReviewCardsData>, host: WideHost): List<@Composable (Modifier) -> Unit> = buildList {
    val review = data.report
    val refs = data.refs
    review.slides.filterIsInstance<ReviewSlide.Totals>().firstOrNull()?.let { slide ->
        add { modifier ->
            WideCard(slide.title, modifier, note = slide.periodNote) {
                TotalLine("Доходы", slide.income, slide.incomeDelta)
                TotalLine("Расходы", slide.expense, slide.expenseDelta)
                TotalLine("Сбережения", slide.savings, slide.savingsDelta)
                slide.transfers?.let { (label, amount) -> WideNote("$label $amount", Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) }
                slide.baseNote?.let { WideNote(it, Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) }
            }
        }
    }
    review.slides.filterIsInstance<ReviewSlide.SavingsRate>().firstOrNull()?.let { slide ->
        add { modifier ->
            WideCard("Норма сбережений", modifier, trailing = { WideLink("По месяцам", { host.openReport(WideReport.IncomeExpense) }) }) {
                if (slide.rate != null) WideFigure(slide.text) else WideNote(slide.text)
                slide.average?.let { WideNote(it) }
                slide.base?.let { WideNote(it) }
                slide.best?.let { WideNote("Лучшая норма за $it мес.", color = MonetaTheme.colors.primary) }
            }
        }
    }
    // A review of a period other than the tab's one cannot be opened by the period of the tab.
    val month = (review.period as? AnalyticsPeriod.Month)?.month.takeIf { review.period != data.period }
    if (review.largest.isNotEmpty()) {
        add { modifier ->
            WideCard("Больше всего ушло на", modifier) {
                review.largest.forEach { row ->
                    val item = CardItem.Category(row.categoryId, month)
                    WideLine(refs.categoryName(row.categoryId), row.amount.number(), { host.show(item) }, avatar = refs.avatar(row.categoryId), selected = host.shown == item)
                }
            }
        }
    }
    if (review.changes.isNotEmpty()) {
        add { modifier ->
            WideCard("Что изменилось", modifier, note = "к прошлому периоду") {
                review.changes.forEach { row ->
                    val item = CardItem.Category(row.categoryId, month)
                    val up = row.delta.diff.amountMinor > 0
                    WideLine(
                        refs.categoryName(row.categoryId), row.delta.diff.number(AmountSign.Explicit), { host.show(item) },
                        icon = if (up) "arrow_upward" else "arrow_downward", selected = host.shown == item,
                    )
                }
            }
        }
    }
    if (review.biggest.isNotEmpty()) {
        add { modifier ->
            WideCard("Крупнейшие траты", modifier, trailing = { WideLink("Все", { host.openReport(WideReport.Top) }) }) {
                review.biggest.forEach { row ->
                    val id = row.flow.operationId.value.toString()
                    WideLine(
                        flowTitle(row.flow, refs), row.flow.amount.number(), { host.openOperation(id) },
                        avatar = refs.avatar(row.flow.categoryId), selected = (host.shown as? CardItem.Operation)?.id == id,
                    )
                }
            }
        }
    }
    review.slides.filterIsInstance<ReviewSlide.Records>().firstOrNull()?.let { slide ->
        add { modifier ->
            WideCard("Рекорды", modifier) {
                slide.rows.forEach { row ->
                    val item = row.date?.let(CardItem::Day)
                    WideLine(row.title, row.value, item?.let { { host.show(it) } }, icon = row.icon, note = row.note, selected = item != null && host.shown == item)
                }
            }
        }
    }
}

@Composable
private fun TotalLine(label: String, amount: Money, delta: DeltaValue?) =
    WideLine(label, amount.number(AmountSign.Auto), null, note = delta?.let { if (it == DeltaValue.New) null else changeText(it) })

@Composable
internal fun ReserveReportCards(host: WideHost) {
    val viewModel = reportViewModel<Unit, ReserveReport>("wide-reserve", Unit) { book, _, _ ->
        book.reserve(AnalyticsPeriod.Month(book.today.yearMonth), YEAR_MONTHS)
    }
    WideReady(viewModel) { data ->
        val report = data.report
        // Savings without a rate are left out of the reserve in silence: the domain has no warning for them.
        val withoutRate = report.accounts.filter { it.countInSavings && it.amount == null }
            .map { AnalyticsWarning.MissingBalanceRate(it.accountId, report.current.date, it.balance.currency) }
        WideScroll {
            RatePlate(data, data.book.warnings + withoutRate, host)
            WideCard(null) {
                ReserveHead(report.current, report, data.today)
                if (report.points.count { it.months != null } >= 2) ReserveChart(report.points, CardChartHeight)
            }
            ReserveFormula(report.current)
            WideCard("Учитывать в сбережениях") {
                if (report.accounts.isEmpty()) WideNote("Счетов вне бюджета пока нет — запасу не из чего складываться.")
                report.accounts.forEach { account ->
                    val name = data.refs.accountName(account.accountId) ?: "Счёт"
                    AccountSwitchRow(account, data) { value -> host.edits.setCountInSavings(account.accountId, name, value) }
                }
                WideNote("Здесь только счета вне бюджета: деньги бюджета нужны на текущие траты.", Modifier.padding(top = 6.dp))
            }
        }
    }
}

private val CardChartHeight = 220.dp

@Composable
internal fun AgeOfMoneyCards(host: WideHost) {
    val viewModel = reportViewModel("wide-age", Unit) { book, _, _ -> book.ageOfMoney(YEAR_MONTHS) }
    WideReady(viewModel) { data ->
        val report = data.report
        WideScroll {
            RatePlate(data, data.book.warnings + report.warnings, host)
            WideCard(null) {
                AgeHead(report)
                if (report.points.count { it.days != null } >= 2) AgeChart(report.points, CardChartHeight)
            }
            HowItCounts()
        }
    }
}
