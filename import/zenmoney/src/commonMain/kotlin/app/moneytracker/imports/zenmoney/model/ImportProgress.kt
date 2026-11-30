package app.moneytracker.imports.zenmoney.model

enum class ImportStage {
    SETTINGS,
    ACCOUNTS,
    CATEGORIES,
    LABELS,
    PAYEES,
    RECURRING,
    OPERATIONS,
    ALLOCATIONS,
    RATES,
    BALANCE_CHECK,
}

data class ImportProgress(
    val stage: ImportStage,
    val done: Int,
    val total: Int,
)
