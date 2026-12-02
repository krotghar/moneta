package app.moneytracker.core.database.internal

internal enum class EntityType {
    ACCOUNT, CATEGORY, PAYEE, TAG, OPERATION, RECURRING_OPERATION, BUDGET_ALLOCATION, CATEGORY_GOAL,
    EXCHANGE_RATE, SETTING, HIDDEN_RECURRING_PATTERN,
}

internal enum class ChangeType { CREATE, UPDATE, DELETE }
