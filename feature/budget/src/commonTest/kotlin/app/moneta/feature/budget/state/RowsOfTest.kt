package app.moneta.feature.budget.state

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.Envelope
import app.moneta.core.budget.Figure
import app.moneta.core.budget.ReferenceEnvelope
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val september = YearMonth(2026, 9)
private val october = YearMonth(2026, 10)
private val meta = RecordMeta(Instant.DISTANT_PAST, Instant.DISTANT_PAST, null, AuthorId(Uuid.NIL))
private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000061"))
private val categories = listOf(Category(food, null, "Food", CategoryKind.EXPENSE, false, false, null, null, null, meta))

private val empty = Figure(Money(0, AMD), emptyList())
private val allocation = Figure.of(AMD, listOf(BreakdownLine.AllocationLine(food, september, Money(10_000, AMD))))
private val spending = Figure.of(
    AMD,
    listOf(-1_250L, 300L).map {
        BreakdownLine.OperationLine(
            OperationId(Uuid.NIL), LocalDate(2026, 9, 5), OperationKind.EXPENSE, AccountId(Uuid.NIL), food,
            Money(it, AMD), null, Money(it, AMD),
        )
    },
)
private val current = BudgetMonth.Active(
    october, AMD, september, empty, listOf(Envelope(food, empty, empty, empty, empty, empty)), emptyList(),
)
private val previousActive = BudgetMonth.Active(
    september, AMD, september, empty, listOf(Envelope(food, empty, allocation, spending, empty, empty)), emptyList(),
)
private val previousBeforeStart = BudgetMonth.BeforeStart(
    september, AMD, october, listOf(ReferenceEnvelope(food, allocation, spending)), emptyList(),
)

class RowsOfTest {

    @Test
    fun `WHEN rows built from the month with its past EXPECT the rows of the allocation screen`() {
        // Prepare
        val budget = BudgetUiMapper.budget(
            BudgetSnapshot.Ready(current, previous = listOf(previousActive)), categories, emptyList(),
        ) as BudgetUiState.Ready
        val screen = AllocateUiMapper.allocate(
            BudgetSnapshot.Ready(current), BudgetSnapshot.Ready(previousActive), categories, emptyMap(),
        ) as AllocateUiState.Ready
        val expected = listOf(Money(10_000, AMD) to Money(1_300, AMD))

        // Do
        val actual = rowsOf(budget)

        // Check
        assertEquals(screen.rows, actual)
        assertEquals<List<Pair<Money?, Money?>>>(expected, actual.map { it.lastMonthAllocated to it.lastMonthSpent })
    }

    @Test
    fun `WHEN month before is before the budget start EXPECT no allocation to repeat`() {
        // Prepare
        val budget = BudgetUiMapper.budget(
            BudgetSnapshot.Ready(current, previous = listOf(previousBeforeStart)), categories, emptyList(),
        ) as BudgetUiState.Ready
        val expected = listOf<Pair<Money?, Money?>>(null to Money(1_300, AMD))

        // Do
        val actual = rowsOf(budget).map { it.lastMonthAllocated to it.lastMonthSpent }

        // Check
        assertEquals(expected, actual)
    }
}
