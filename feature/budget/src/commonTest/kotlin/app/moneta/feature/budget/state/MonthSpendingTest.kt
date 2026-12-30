package app.moneta.feature.budget.state

import app.moneta.core.budget.BudgetCalculator
import app.moneta.core.budget.BudgetInput
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.RateTable
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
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
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)
private val meta = RecordMeta(Instant.DISTANT_PAST, Instant.DISTANT_PAST, null, AuthorId(Uuid.NIL))
private val home = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000091"))
private val rent = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000092"))
private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000093"))
private val card = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000094"))
private val categories = listOf(
    Category(home, null, "Home", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(rent, home, "Rent", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(food, null, "Food", CategoryKind.EXPENSE, false, false, null, null, null, meta),
)
private val details = listOf(
    LocalDate(2026, 12, 2) to OperationDetails.Expense(card, 1_000_000, home, null),
    LocalDate(2026, 12, 3) to OperationDetails.Income(card, 200_000, rent, null),
    LocalDate(2026, 12, 4) to OperationDetails.Expense(card, 50_000, food, null),
    LocalDate(2026, 11, 4) to OperationDetails.Expense(card, 100_000, food, null),
    LocalDate(2026, 11, 5) to OperationDetails.Income(card, 300_000, food, null),
)
private val ledger = BudgetCalculator.calculate(
    BudgetInput(
        mainCurrency = AMD,
        startMonth = november,
        accounts = listOf(
            Account(card, "Card", AccountType.CARD, AMD, true, false, Money(9_000_000, AMD), LocalDate(2026, 1, 1), null, null, meta),
        ),
        categories = categories,
        operations = details.mapIndexed { index, (date, details) ->
            Operation(
                OperationId(Uuid.parse("00000000-0000-0000-0000-0000000004${10 + index}")), date, details, null, emptySet(),
                null, null, null, meta,
            )
        },
        allocations = emptyList(),
        rates = RateTable(emptyList(), AMD),
        today = LocalDate(2026, 12, 10),
    ),
    december,
)
private val snapshot = BudgetSnapshot.Ready(ledger.month(december), previous = listOf(ledger.month(november)))
private val state = BudgetUiMapper.budget(snapshot, categories, emptyList()) as BudgetUiState.Ready

class MonthSpendingTest {

    @Test
    fun `WHEN part of the spending came back EXPECT it is taken off the month and its group`() {
        // Prepare
        val expected = listOf(850_000L, 800_000L, 850_000L, 800_000L)

        // Do
        val rows = budgetRows(state, emptySet(), december, emptySet())
        val actual = listOf(
            monthSpent(state.envelopes, AMD),
            state.groups.first { it.categoryId == home }.spent,
            rows.first { it.key == BudgetRowKey.Total }.spent,
            rows.first { it.key == BudgetRowKey.Group(home) }.spent,
        ).map { it.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more came back last month than was spent EXPECT no amount to repeat`() {
        // Prepare
        val expected: List<Money?> = listOf(null, null)

        // Do
        val actual = listOf(
            rowsOf(state).first { it.categoryId == food }.lastMonthSpent,
            AllocateUiMapper.lastMonthSpending(BudgetSnapshot.Ready(ledger.month(november)), AMD)[food],
        )

        // Check
        assertEquals(expected, actual)
    }
}
