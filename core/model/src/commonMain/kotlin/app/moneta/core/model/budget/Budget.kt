package app.moneta.core.model.budget

import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlinx.datetime.YearMonth
import kotlin.jvm.JvmInline
import kotlin.uuid.Uuid

@JvmInline
value class BudgetAllocationId(val value: Uuid)

data class BudgetAllocation(
    val id: BudgetAllocationId,
    val categoryId: CategoryId,
    val month: YearMonth,
    val amount: Money,
    val externalRef: ExternalRef?,
    val meta: RecordMeta,
)

data class AllocationChange(
    val categoryId: CategoryId,
    val month: YearMonth,
    val amount: Money,
    val externalRef: ExternalRef? = null,
)

@JvmInline
value class CategoryGoalId(val value: Uuid)

enum class GoalType { MONTHLY_AMOUNT, TARGET_AMOUNT, TARGET_BY_DATE }

data class CategoryGoal(
    val id: CategoryGoalId,
    val categoryId: CategoryId,
    val type: GoalType,
    val amount: Money,
    val targetMonth: YearMonth?,
    val meta: RecordMeta,
)

data class BudgetSettings(
    val mainCurrency: CurrencyCode?,
    val startMonth: YearMonth?,
)
