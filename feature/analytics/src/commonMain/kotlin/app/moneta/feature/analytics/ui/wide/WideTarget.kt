package app.moneta.feature.analytics.ui.wide

import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.analytics.report.TopKind
import app.moneta.core.navigation.AnalyticsAgeOfMoneyRoute
import app.moneta.core.navigation.AnalyticsCalendarRoute
import app.moneta.core.navigation.AnalyticsCapitalRoute
import app.moneta.core.navigation.AnalyticsCategoriesRoute
import app.moneta.core.navigation.AnalyticsCategoryRoute
import app.moneta.core.navigation.AnalyticsCompareRoute
import app.moneta.core.navigation.AnalyticsIncomeExpenseRoute
import app.moneta.core.navigation.AnalyticsOpsRoute
import app.moneta.core.navigation.AnalyticsPayeesRoute
import app.moneta.core.navigation.AnalyticsPlanFactRoute
import app.moneta.core.navigation.AnalyticsRecurringRoute
import app.moneta.core.navigation.AnalyticsReserveRoute
import app.moneta.core.navigation.AnalyticsReviewRoute
import app.moneta.core.navigation.AnalyticsTopRoute
import app.moneta.core.navigation.AnalyticsTrendsRoute
import app.moneta.core.navigation.AnalyticsWhyRoute
import app.moneta.core.navigation.Route
import kotlinx.datetime.LocalDate
import kotlin.uuid.Uuid

/** What a wide window opens for the route of a phone screen: the same report and, if it was about one thing, its card. */
internal class WideTarget(val report: WideReport, val card: CardItem? = null)

internal fun wideTarget(route: Route): WideTarget = when (route) {
    is AnalyticsReviewRoute -> WideTarget(WideReport.Review)
    AnalyticsTrendsRoute -> WideTarget(WideReport.Trends)
    AnalyticsCategoriesRoute -> WideTarget(WideReport.Categories)
    is AnalyticsCategoryRoute -> WideTarget(WideReport.Overview, categoryItem(route.categoryId))
    is AnalyticsWhyRoute -> WideTarget(WideReport.Compare, categoryItem(route.categoryId))
    is AnalyticsOpsRoute -> opsTarget(route)
    AnalyticsCompareRoute -> WideTarget(WideReport.Compare)
    AnalyticsIncomeExpenseRoute -> WideTarget(WideReport.IncomeExpense)
    AnalyticsCapitalRoute -> WideTarget(WideReport.Capital)
    AnalyticsPlanFactRoute -> WideTarget(WideReport.PlanFact)
    AnalyticsReserveRoute -> WideTarget(WideReport.Reserve)
    AnalyticsAgeOfMoneyRoute -> WideTarget(WideReport.AgeOfMoney)
    AnalyticsTopRoute -> WideTarget(WideReport.Top)
    AnalyticsPayeesRoute -> WideTarget(WideReport.Payees)
    AnalyticsCalendarRoute -> WideTarget(WideReport.Calendar)
    AnalyticsRecurringRoute -> WideTarget(WideReport.Recurring)
    // «Темп месяца» is a part of the overview.
    else -> WideTarget(WideReport.Overview)
}

private fun opsTarget(route: AnalyticsOpsRoute): WideTarget {
    val date = route.date
    val category = route.categoryId
    val payee = route.payeeId
    return when {
        date != null -> WideTarget(WideReport.Calendar, CardItem.Day(LocalDate.parse(date)))
        category != null -> WideTarget(WideReport.Overview, categoryItem(category, ownOnly = !route.includeSubcategories))
        payee != null -> WideTarget(WideReport.Payees, CardItem.Payee(PayeeId(Uuid.parse(payee)), TopKind.EXPENSES))
        else -> WideTarget(WideReport.Overview)
    }
}

private fun categoryItem(id: String, ownOnly: Boolean = false) = CardItem.Category(CategoryId(Uuid.parse(id)), ownOnly = ownOnly)
