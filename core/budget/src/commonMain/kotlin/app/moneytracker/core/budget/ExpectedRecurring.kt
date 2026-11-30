package app.moneytracker.core.budget

import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.recurring.RecurringOperationId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

/** A planned, not yet confirmed occurrence of a recurring expense (P4): shown, never counted. */
data class ExpectedRecurring(
    val recurringOperationId: RecurringOperationId,
    val categoryId: CategoryId,
    val date: LocalDate,
    val amount: Money,
)

/** Implemented by recurring operations (3.1). */
fun interface ExpectedRecurringSource {
    fun observeExpected(month: YearMonth): Flow<List<ExpectedRecurring>>
}

object NoExpectedRecurring : ExpectedRecurringSource {
    override fun observeExpected(month: YearMonth): Flow<List<ExpectedRecurring>> = flowOf(emptyList())
}
