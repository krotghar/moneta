package app.moneytracker.core.navigation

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

@Serializable
data object ImportRoute : Route

@Serializable
data object BackupRoute : Route

@Serializable
data object SettingsRoute : Route
