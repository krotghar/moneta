package app.moneta.core.budget

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.budget.BudgetAllocation
import app.moneta.core.model.budget.BudgetAllocationId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

private val AMD = CurrencyCode("AMD")
private val meta = RecordMeta(Instant.fromEpochMilliseconds(0), Instant.fromEpochMilliseconds(0), null, AuthorId(Uuid.fromLongs(0, 1)))
private val card = AccountId(Uuid.fromLongs(1, 1))
private val deposit = AccountId(Uuid.fromLongs(1, 2))
private val food = CategoryId(Uuid.fromLongs(2, 1))
private val saving = CategoryId(Uuid.fromLongs(2, 2))
private val none = CategoryId.UNCATEGORIZED
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)

private fun category(id: CategoryId, name: String) = Category(id, null, name, CategoryKind.EXPENSE, false, id == none, null, null, null, meta)

private fun operation(n: Long, month: YearMonth, details: OperationDetails) =
    Operation(OperationId(Uuid.fromLongs(3, n)), LocalDate(month.year, month.month, 10), details, null, emptySet(), null, null, null, meta)

private fun allocation(n: Long, month: YearMonth, id: CategoryId, amount: Long) =
    BudgetAllocation(BudgetAllocationId(Uuid.fromLongs(4, n)), id, month, Money(amount, AMD), null, meta)

class SetAsideHistoryTest {
    private val input = BudgetInput(
        mainCurrency = AMD,
        startMonth = october,
        accounts = listOf(
            Account(card, "Card", AccountType.CARD, AMD, true, false, Money(100_000, AMD), LocalDate(2026, 1, 1), null, null, meta),
            Account(deposit, "Deposit", AccountType.DEPOSIT, AMD, false, false, Money(0, AMD), LocalDate(2026, 1, 1), null, null, meta),
        ),
        categories = listOf(category(none, "None"), category(food, "Food"), category(saving, "Saving")),
        operations = listOf(
            operation(1, october, OperationDetails.Income(card, 300_000, null, null)),
            operation(2, october, OperationDetails.Expense(card, 40_000, food, null)),
            operation(3, october, OperationDetails.Transfer(card, 20_000, deposit, 20_000, null)),
            operation(4, october, OperationDetails.Transfer(card, 30_000, deposit, 30_000, saving)),
            operation(5, october, OperationDetails.Expense(card, 7_000, null, null)),
            operation(6, november, OperationDetails.Income(card, 250_000, null, null)),
            operation(7, november, OperationDetails.Expense(card, 70_000, food, null)),
            operation(8, november, OperationDetails.Transfer(card, 40_000, deposit, 40_000, null)),
        ),
        allocations = listOf(
            allocation(1, october, food, 50_000), allocation(2, october, saving, 30_000),
            allocation(3, november, food, 50_000),
        ),
        rates = RateTable(emptyList(), AMD),
        today = LocalDate(2026, 12, 26),
    )

    /** The user covered «Без категории» of November before transfers without a category left it. */
    private val covered = input.copy(allocations = input.allocations + allocation(4, november, none, 40_000))

    private fun moneyByMonth(of: BudgetInput) = listOf(october, november, december).map { month ->
        val active = BudgetCalculator.calculate(of, december).month(month) as BudgetMonth.Active
        val later = active.free.lines.filterIsInstance<BreakdownLine.FutureAllocationsLine>().sumOf { -it.amount.amountMinor }
        active.free.total.amountMinor + later + active.envelopes.sumOf { it.available.total.amountMinor }
    }

    @Test
    fun `WHEN money set aside without an envelope EXPECT free money of every month without it`() {
        // Prepare
        val expected = listOf(250_000L, 453_000L, 443_000L)

        // Do
        val actual = listOf(october, november, december).map { month ->
            (BudgetCalculator.calculate(input, december).month(month) as BudgetMonth.Active).free.total.amountMinor
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money set aside with and without an envelope EXPECT free plus envelopes equals budget accounts every month`() {
        // Prepare
        val expected = listOf(303_000L, 443_000L, 443_000L)

        // Do
        val actual = moneyByMonth(input)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN uncategorized was covered by hand EXPECT free plus envelopes still equals budget accounts every month`() {
        // Prepare
        val expected = listOf(303_000L, 443_000L, 443_000L)

        // Do
        val actual = moneyByMonth(covered)

        // Check
        assertEquals(expected, actual)
    }
}
