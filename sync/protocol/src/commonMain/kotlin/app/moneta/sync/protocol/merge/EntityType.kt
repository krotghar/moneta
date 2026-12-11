package app.moneta.sync.protocol.merge

/** Имена совпадают с `EntityType` клиента. */
enum class EntityType {
    ACCOUNT,
    CATEGORY,
    PAYEE,
    TAG,
    OPERATION,
    RECURRING_OPERATION,
    RECURRING_OCCURRENCE,
    BUDGET_ALLOCATION,
    CATEGORY_GOAL,
    EXCHANGE_RATE,
    SETTING,
    HIDDEN_RECURRING_PATTERN,
    SAVINGS_GOAL,
    GOAL_MOVE,
}
