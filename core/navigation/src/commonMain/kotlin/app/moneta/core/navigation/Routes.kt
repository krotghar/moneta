package app.moneta.core.navigation

import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute : Route

@Serializable
data object OperationsRoute : Route

@Serializable
data class OperationEditorRoute(val operationId: String? = null) : Route

@Serializable
data object AccountsRoute : Route

@Serializable
data class AccountEditorRoute(val accountId: String? = null) : Route

@Serializable
data object CategoriesRoute : Route

@Serializable
data class CategoryEditorRoute(val categoryId: String? = null) : Route

@Serializable
data object PayeesRoute : Route

@Serializable
data object TagsRoute : Route

@Serializable
data object CurrenciesRoute : Route

@Serializable
data class CurrencyRatesRoute(val currencyCode: String) : Route

@Serializable
data object CurrencyCalculatorRoute : Route

@Serializable
data class BudgetRoute(val month: String? = null) : Route

@Serializable
data class EnvelopeDetailsRoute(val categoryId: String, val month: String) : Route

/** The «Аналитика» tab: the summary of the reports. */
@Serializable
data object AnalyticsRoute : Route

// Reports of the «Аналитика» tab (3.4), opened only inside its stack: ids are UUID strings, months "YYYY-MM",
// dates ISO, enums by name.

/** Темп месяца; with [categoryId] — the envelope mode. */
@Serializable
data class AnalyticsPaceRoute(val categoryId: String? = null) : Route

@Serializable
data object AnalyticsTrendsRoute : Route

/** Расходы по категориям. */
@Serializable
data object AnalyticsCategoriesRoute : Route

/** One top-level category: months, trend, subcategories; [tagId] — the tag filter carried from «Расходы по категориям». */
@Serializable
data class AnalyticsCategoryRoute(val categoryId: String, val tagId: String? = null) : Route

/** Почему выросло; [base] — `ComparisonBase` name. */
@Serializable
data class AnalyticsWhyRoute(val categoryId: String, val base: String = "AVERAGE_3") : Route

/** Операции отчёта — the flows behind a number, in the tab period unless [date] (calendar day) or [from]–[to] is given. */
@Serializable
data class AnalyticsOpsRoute(
    val categoryId: String? = null,
    val includeSubcategories: Boolean = true,
    val date: String? = null,
    val payeeId: String? = null,
    val from: String? = null,
    val to: String? = null,
    val tagId: String? = null,
) : Route

/** Сравнение с обычным. */
@Serializable
data object AnalyticsCompareRoute : Route

/** Доходы и расходы. */
@Serializable
data object AnalyticsIncomeExpenseRoute : Route

@Serializable
data object AnalyticsCapitalRoute : Route

/** Бюджет: план и факт. */
@Serializable
data object AnalyticsPlanFactRoute : Route

/** Запас. */
@Serializable
data object AnalyticsReserveRoute : Route

/** Крупнейшие операции. */
@Serializable
data object AnalyticsTopRoute : Route

/** Календарь расходов. */
@Serializable
data object AnalyticsCalendarRoute : Route

/** Повторяющиеся платежи. */
@Serializable
data object AnalyticsRecurringRoute : Route

@Serializable
data object ImportRoute : Route

@Serializable
data object BackupRoute : Route

@Serializable
data object SettingsRoute : Route
