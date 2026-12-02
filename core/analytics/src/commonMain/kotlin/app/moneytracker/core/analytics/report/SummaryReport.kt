package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.PeriodClip
import app.moneytracker.core.analytics.clip

/** Everything the summary screen shows; each field is the report of the same name, nothing is computed on top. */
data class AnalyticsSummary(
    val clip: PeriodClip,
    val isEmpty: Boolean,
    val pace: PaceReport,
    val trends: TrendsReport,
    val categories: CategoriesReport,
    val incomeExpense: IncomeExpenseReport,
    val capital: CapitalReport,
    val planFact: PlanFactReport,
    /** Against the previous period. */
    val compare: CompareReport,
    val recurring: RecurringSummary,
    /** The three biggest expenses. */
    val top: TopReport,
    /** The last month of the period. */
    val calendar: CalendarMonth,
    val weekdays: WeekdayReport,
    val reserve: ReserveReport,
)

fun AnalyticsBook.summary(period: AnalyticsPeriod): AnalyticsSummary = AnalyticsSummary(
    clip = period.clip(today),
    isEmpty = isEmpty,
    pace = pace(period),
    trends = trends(period),
    categories = categories(period),
    incomeExpense = incomeExpense(period),
    capital = capital(period),
    planFact = planFact(period),
    compare = compare(period, ComparisonBase.PREVIOUS),
    recurring = recurringSummary(),
    top = top(period, limit = 3),
    calendar = calendarMonth(period.lastMonth),
    weekdays = weekdays(period),
    reserve = reserve(period),
)
