package app.moneytracker.imports.zenmoney.model

import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.money.Money
import app.moneytracker.imports.zenmoney.rates.RatesLoadResult

enum class EntityKind { ACCOUNT, CATEGORY, LABEL, PAYEE, OPERATION, ALLOCATION, RECURRING }

enum class SkipReason {
    ZEN_DELETED,
    ACCOUNT_DELETED_LOCALLY,
    ACCOUNT_NOT_IMPORTED,
    CATEGORY_DELETED_LOCALLY,
    COUNTERPARTY_MISSING,
    COUNTERPARTY_DELETED_LOCALLY,
    UNSUPPORTED_SHAPE,
    CURRENCY_MISMATCH,
    UNKNOWN_INSTRUMENT,
    INVALID_AMOUNT,
    BUDGET_ZERO,
    BUDGET_INCOME_NOT_MOVED,
    BUDGET_TOTAL_ROW,
    BUDGET_NO_CATEGORY,
    BUDGET_BEFORE_HISTORY,
    BUDGET_USER_VALUE_KEPT,
    REMINDER_NOT_SELECTED,
    REMINDER_ONE_TIME,
    LOCAL_EDIT_NEWER,
    ACCOUNT_CURRENCY_LOCKED,
    ACCOUNT_KEPT_LOCAL,
    BUDGET_CURRENCY_DIFFERS,
    RECORD_REJECTED,
}

data class EntityCounters(
    val created: Int = 0,
    val updated: Int = 0,
    val unchanged: Int = 0,
    val deletedHere: Int = 0,
    val skipped: Map<SkipReason, Int> = emptyMap(),
)

data class BalanceMismatch(
    val accountId: AccountId,
    val expected: Money,
    val actual: Money,
)

enum class ImportWarningKind {
    MAIN_CURRENCY_DIFFERS,
    BUDGET_INCLUDES_PLANNED,
    LOAN_TERMS_INCOMPLETE,
    AMOUNTS_ROUNDED,
    REMINDER_POINTS_IGNORED,
    RECURRING_LINK_ONLY_ON_CREATE,
    TRANSFER_TAGS_AS_LABELS,
}

data class ImportWarning(
    val kind: ImportWarningKind,
    val count: Int = 1,
)

data class ImportReport(
    val entities: Map<EntityKind, EntityCounters>,
    val referenceAllocations: Int,
    val balanceMismatches: List<BalanceMismatch>,
    val ratesResult: RatesLoadResult?,
    val warnings: List<ImportWarning>,
)
