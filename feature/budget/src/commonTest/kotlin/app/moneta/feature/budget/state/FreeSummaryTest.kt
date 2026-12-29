package app.moneta.feature.budget.state

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetCalculator
import app.moneta.core.budget.BudgetInput
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.RateTable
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
import app.moneta.core.model.money.sum
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)
private val meta = RecordMeta(Instant.DISTANT_PAST, Instant.DISTANT_PAST, null, AuthorId(Uuid.NIL))
private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000b1"))
private val card = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val deposit = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
private val loan = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000013"))
private val day = LocalDate(2026, 1, 1)

private val toDeposit = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000601")), LocalDate(2026, 11, 3),
    OperationDetails.Transfer(card, 7_000, deposit, 7_000, null), null, emptySet(), null, null, null, meta,
)
private val loanPayment = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000602")), LocalDate(2026, 11, 4),
    OperationDetails.Transfer(card, 3_000, loan, 3_000, null), null, emptySet(), null, null, null, meta,
)
private val salary = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000603")), LocalDate(2026, 11, 5),
    OperationDetails.Income(card, 50_000, null, null), null, emptySet(), null, null, null, meta,
)
private val fromDeposit = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000605")), LocalDate(2026, 11, 6),
    OperationDetails.Transfer(deposit, 2_000, card, 2_000, null), null, emptySet(), null, null, null, meta,
)
private val fromLoan = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000606")), LocalDate(2026, 11, 7),
    OperationDetails.Transfer(loan, 1_000, card, 1_000, null), null, emptySet(), null, null, null, meta,
)
private val overspent = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000604")), LocalDate(2026, 10, 5),
    OperationDetails.Expense(card, 900, food, null), null, emptySet(), null, null, null, meta,
)
private val free = (
    BudgetCalculator.calculate(
        BudgetInput(
            mainCurrency = AMD,
            startMonth = october,
            accounts = listOf(
                Account(card, "Card", AccountType.CARD, AMD, true, false, Money(100_000, AMD), day, null, null, meta),
                Account(deposit, "Deposit", AccountType.DEPOSIT, AMD, false, false, Money(0, AMD), day, null, null, meta),
                Account(loan, "Loan", AccountType.LOAN, AMD, false, false, Money(-90_000, AMD), day, null, null, meta),
            ),
            categories = listOf(Category(food, null, "Food", CategoryKind.EXPENSE, false, false, null, null, null, meta)),
            operations = listOf(overspent, toDeposit, loanPayment, salary, fromDeposit, fromLoan),
            allocations = listOf(
                BudgetAllocation(BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000701")), food, november, Money(4_000, AMD), null, meta),
                BudgetAllocation(BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000702")), food, december, Money(2_000, AMD), null, meta),
            ),
            rates = RateTable(emptyList(), AMD),
            today = LocalDate(2026, 11, 10),
        ),
        november,
    ).month(november) as BudgetMonth.Active
    ).free

class FreeSummaryTest {

    @Test
    fun `WHEN free money summed up by parts EXPECT them to add up to it`() {
        // Prepare
        val expected = free.total

        // Do
        val actual = freeSummary(free).map { it.amount }.sum(AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN free money summed up EXPECT every line in exactly one part`() {
        // Prepare
        val expected = free.lines.size to free.lines.toSet()

        // Do
        val lines = freeSummary(free).flatMap { it.lines }
        val actual = lines.size to lines.toSet()

        // Check
        assertEquals<Pair<Int, Set<BreakdownLine>>>(expected, actual)
    }

    @Test
    fun `WHEN month has a transfer to a deposit and a loan payment EXPECT only the first as money out of the budget`() {
        // Prepare
        val expected = listOf(toDeposit.id)

        // Do
        val actual = freeSummary(free).first { it.kind == FreeKind.TransfersOut }.lines
            .map { (it as BreakdownLine.OperationLine).operationId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month has incomes, a past minus and later allocations EXPECT a part for each`() {
        // Prepare
        val expected = listOf(
            FreeKind.Previous, FreeKind.Income, FreeKind.FromSavings, FreeKind.TransfersOut, FreeKind.Overspending, FreeKind.Allocated, FreeKind.SetAside,
        )

        // Do
        val actual = freeSummary(free).map { it.kind }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money came from a deposit and from a loan EXPECT only the first apart from the incomes`() {
        // Prepare
        val expected = listOf(salary.id, fromLoan.id) to listOf(fromDeposit.id)

        // Do
        val parts = freeSummary(free).associate { part -> part.kind to part.lines.filterIsInstance<BreakdownLine.OperationLine>().map { it.operationId } }
        val actual = parts[FreeKind.Income] to parts[FreeKind.FromSavings]

        // Check
        assertEquals<Pair<List<OperationId>?, List<OperationId>?>>(expected, actual)
    }
}
