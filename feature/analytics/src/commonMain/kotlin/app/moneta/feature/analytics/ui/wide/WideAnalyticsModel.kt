package app.moneta.feature.analytics.ui.wide

import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.report.RecurringPattern
import app.moneta.core.analytics.report.TopKind
import app.moneta.core.designsystem.text.ReportName
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurringPatternKey
import app.moneta.feature.analytics.ui.shiftedBy
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth

/**
 * A report of the wide layout. [isTab] — in the row of tabs, the others are in the menu «Ещё отчёты»; without
 * [byPeriod] the report is always about now, so there is no month to choose.
 */
internal enum class WideReport(val title: String, val icon: String, val isTab: Boolean = false, val byPeriod: Boolean = true) {
    Overview(ReportName.Overview.title, "dashboard", isTab = true),
    Categories(ReportName.Categories.title, "category", isTab = true),
    IncomeExpense(ReportName.IncomeExpense.title, "bar_chart", isTab = true),
    Payees(ReportName.Payees.title, "storefront", isTab = true),
    Capital(ReportName.Capital.title, "account_balance", isTab = true, byPeriod = false),
    Calendar(ReportName.Calendar.title, "calendar_month", isTab = true),
    Review(ReportName.Review.title, "auto_awesome"),
    Compare(ReportName.Compare.title, "compare_arrows"),
    Trends(ReportName.Trends.title, "trending_up", byPeriod = false),
    PlanFact(ReportName.PlanFact.title, "fact_check"),
    Recurring(ReportName.Recurring.title, "event_repeat", byPeriod = false),
    Top(ReportName.Top.title, "format_list_numbered"),
    Reserve(ReportName.Reserve.title, "savings", byPeriod = false),
    AgeOfMoney(ReportName.AgeOfMoney.title, "hourglass", byPeriod = false),
    ;

    /** The report [steps] further in the order of the tabs and the menu, around the ends. */
    fun next(steps: Int): WideReport = entries[(ordinal + steps).mod(entries.size)]
}

/** What the card next to a report shows. */
internal sealed interface CardItem {
    /**
     * [month] `null` — the period of the tab; [ownOnly] — without the subcategories. [ofTab] — opened from a report of that
     * period: choosing its month in the card again gives `null` back.
     */
    data class Category(
        val id: CategoryId,
        val month: YearMonth? = null,
        val ownOnly: Boolean = false,
        val ofTab: Boolean = month == null,
    ) : CardItem

    /** [id] `null` — the operations without a payee. */
    data class Payee(val id: PayeeId?, val kind: TopKind) : CardItem

    data class Day(val date: LocalDate) : CardItem

    /** The [key] may be of several patterns; their first operations differ. */
    data class Pattern(val key: RecurringPatternKey, val first: OperationId) : CardItem {
        constructor(pattern: RecurringPattern) : this(pattern.key, pattern.occurrences.first().operationId)
    }

    /** The form of an operation; closed, it gives the card back to [from]. */
    data class Operation(val id: String, val from: CardItem?) : CardItem
}

/** The open report and its card, kept while the user is in another section. */
internal class WideAnalyticsModel(initial: WideReport = WideReport.Overview, card: CardItem? = null) : ViewModel() {
    val report = mutableStateOf(initial)
    val card = mutableStateOf(card)
}

/** The month a report of one month shows for [period]: its last one that has begun. */
internal fun monthOf(period: AnalyticsPeriod, today: LocalDate): YearMonth = minOf(period.lastMonth, today.yearMonth)

/**
 * The last month of a window of [size] months that has [month] in it: the current one while it can be, so choosing a
 * month of the window does not move it.
 */
internal fun windowEnd(month: YearMonth, current: YearMonth, size: Int): YearMonth =
    if (month > current.shiftedBy(-size)) current else month
