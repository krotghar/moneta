package app.moneta.core.navigation

import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute : Route

@Serializable
data object OperationsRoute : Route

/**
 * The operation editor. With [recurringId] it is the «Провести» mode of a recurring rule: [occurrenceDate] (ISO) is
 * the planned date of the occurrence and [operationId] is not used; [editPlanned] opens a one-time rule on its own
 * planned date («Изменить» of the planned sheet) instead of today. Ids are UUID strings.
 *
 * The `prefill*` fields open a new operation filled from a bank statement row; the mode is on when
 * [prefillAmountMinor] is set. [prefillKind] is `EXPENSE` or `INCOME`, [prefillAmountMinor] is in the account
 * currency, [prefillDate] is ISO. [prefillOriginalAmountMinor] with [prefillOriginalCurrency] is the amount of a
 * purchase in a foreign currency. [prefillKind] alone (`EXPENSE`, `INCOME` or `TRANSFER`, no amount) opens an empty new
 * operation on that kind, as the app shortcuts do; [prefillKind] with [prefillAccountId] and no amount opens it on that
 * account (the «Счёт» widget). [prefillToAccountId] with `TRANSFER` and no amount makes that account the receiving one
 * (a payment to a loan from its card).
 */
@Serializable
data class OperationEditorRoute(
    val operationId: String? = null,
    val recurringId: String? = null,
    val occurrenceDate: String? = null,
    val editPlanned: Boolean = false,
    val prefillAccountId: String? = null,
    val prefillKind: String? = null,
    val prefillAmountMinor: Long? = null,
    val prefillDate: String? = null,
    val prefillComment: String? = null,
    val prefillOriginalAmountMinor: Long? = null,
    val prefillOriginalCurrency: String? = null,
    val prefillToAccountId: String? = null,
) : Route

/** The list of people with debts («Долги»), opened from «Счета». */
@Serializable
data object DebtsRoute : Route

/** The card of a person with debts; [payeeId] is a UUID string. */
@Serializable
data class DebtPersonRoute(val payeeId: String) : Route

/**
 * A new debt operation. [payeeId] preselects the person (UUID string), [kind] is a `DebtEntryKind` name (`GIVE`, `TAKE`,
 * `RETURN`); without it the screen starts on «Дал».
 */
@Serializable
data class DebtEntryRoute(val payeeId: String? = null, val kind: String? = null) : Route

/** The list of recurring rules («Регулярные»), opened from the «Операции» header. */
@Serializable
data object RecurringRoute : Route

/**
 * The form of a recurring rule. [recurringId] — edit the rule, otherwise a new one. [fromOperationId] with [unit]
 * (a `PeriodUnit` name) and [step] prefills it from an operation («Сделать регулярной» in the analytics).
 * [loanAccountId] prefills a transfer to the loan account from its schedule.
 */
@Serializable
data class RecurringFormRoute(
    val recurringId: String? = null,
    val fromOperationId: String? = null,
    val unit: String? = null,
    val step: Int? = null,
    val loanAccountId: String? = null,
) : Route

@Serializable
data object AccountsRoute : Route

@Serializable
data class LoanScheduleRoute(val accountId: String) : Route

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

/** Итоги месяца / года; [page] — открытый слайд (превью и возврат). */
@Serializable
data class AnalyticsReviewRoute(val page: Int = 0) : Route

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

/** Возраст денег. */
@Serializable
data object AnalyticsAgeOfMoneyRoute : Route

/** Крупнейшие операции. */
@Serializable
data object AnalyticsTopRoute : Route

/** Получатели. */
@Serializable
data object AnalyticsPayeesRoute : Route

/** Календарь расходов. */
@Serializable
data object AnalyticsCalendarRoute : Route

/** Повторяющиеся платежи. */
@Serializable
data object AnalyticsRecurringRoute : Route

@Serializable
data object ImportRoute : Route

/** Reconciliation of an account with a bank statement; [accountId] (UUID string) preselects the account. */
@Serializable
data class ReconcileRoute(val accountId: String? = null) : Route

@Serializable
data object BackupRoute : Route

@Serializable
data object SettingsRoute : Route

@Serializable
data object SyncRoute : Route

/** The spending without a category to sort out (8.6), opened from «Бюджет» and from the feed. */
@Serializable
data object UncategorizedRoute : Route
