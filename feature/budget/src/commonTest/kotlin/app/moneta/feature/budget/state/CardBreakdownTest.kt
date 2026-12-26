package app.moneta.feature.budget.state

import app.moneta.core.budget.BudgetCalculator
import app.moneta.core.budget.BudgetInput
import app.moneta.core.budget.BudgetSnapshot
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
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)
private val meta = RecordMeta(Instant.DISTANT_PAST, Instant.DISTANT_PAST, null, AuthorId(Uuid.NIL))
private val home = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000a1"))
private val rent = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000a2"))
private val utilities = CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000a3"))
private val card = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val categories = listOf(
    Category(home, null, "Home", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(rent, home, "Rent", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(utilities, home, "Utilities", CategoryKind.EXPENSE, false, false, null, null, null, meta),
)

private val rentExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000401")), LocalDate(2026, 12, 3),
    OperationDetails.Expense(card, 9_000, rent, null), null, emptySet(), null, null, null, meta,
)
private val utilitiesExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000402")), LocalDate(2026, 12, 4),
    OperationDetails.Expense(card, 5_000, utilities, null), null, emptySet(), null, null, null, meta,
)
private val utilitiesRefund = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000403")), LocalDate(2026, 12, 5),
    OperationDetails.Income(card, 1_000, utilities, null), null, emptySet(), null, null, null, meta,
)
private val homeExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000404")), LocalDate(2026, 12, 6),
    OperationDetails.Expense(card, 700, home, null), null, emptySet(), null, null, null, meta,
)
private val homeNovember = BudgetAllocation(BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000501")), home, november, Money(4_000, AMD), null, meta)
private val homeDecember = BudgetAllocation(BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000502")), home, december, Money(2_000, AMD), null, meta)
private val rentDecember = BudgetAllocation(BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000503")), rent, december, Money(8_000, AMD), null, meta)
private val utilitiesDecember = BudgetAllocation(BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000504")), utilities, december, Money(3_000, AMD), null, meta)

private val state = BudgetUiMapper.budget(
    BudgetSnapshot.Ready(
        BudgetCalculator.calculate(
            BudgetInput(
                mainCurrency = AMD,
                startMonth = november,
                accounts = listOf(
                    Account(card, "Card", AccountType.CARD, AMD, true, false, Money(100_000, AMD), LocalDate(2026, 1, 1), null, null, meta),
                ),
                categories = categories,
                operations = listOf(rentExpense, utilitiesExpense, utilitiesRefund, homeExpense),
                allocations = listOf(homeNovember, homeDecember, rentDecember, utilitiesDecember),
                rates = RateTable(emptyList(), AMD),
                today = LocalDate(2026, 12, 10),
            ),
            december,
        ).month(december),
    ),
    categories,
    emptyList(),
) as BudgetUiState.Ready

class CardBreakdownTest {

    @Test
    fun `WHEN envelope listed by parts EXPECT them to add up to available`() {
        // Prepare
        val expected = state.envelopes.map { it.available?.total }

        // Do
        val actual = state.envelopes.map { envelope -> envelopeParts(envelope).map { it.amount }.sum(AMD) }

        // Check
        assertEquals<List<Money?>>(expected, actual)
    }

    @Test
    fun `WHEN group money covers a subcategory and there are refunds EXPECT every part listed`() {
        // Prepare
        val expected = listOf(
            listOf(PartKind.Carry, PartKind.Allocated, PartKind.Spent, PartKind.Covered),
            listOf(PartKind.Carry, PartKind.Allocated, PartKind.Spent, PartKind.Covered),
            listOf(PartKind.Carry, PartKind.Allocated, PartKind.Spent, PartKind.Refunds, PartKind.Covered),
        )

        // Do
        val actual = listOf(home, rent, utilities).map { id ->
            envelopeParts(state.envelopes.first { it.categoryId == id }).map { it.kind }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN group listed by own money and subcategories EXPECT them to add up to the group`() {
        // Prepare
        val group = state.groups.first { it.categoryId == home }
        val expected = group.available

        // Do
        val actual = groupMembers(state, group).all.map { it.available!!.total }.sum(AMD)

        // Check
        assertEquals<Money?>(expected, actual)
    }
}
