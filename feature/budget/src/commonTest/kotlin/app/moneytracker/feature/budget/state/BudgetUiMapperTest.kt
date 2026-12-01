package app.moneytracker.feature.budget.state

import app.moneytracker.core.budget.BreakdownLine
import app.moneytracker.core.budget.BudgetMonth
import app.moneytracker.core.budget.BudgetSnapshot
import app.moneytracker.core.budget.Envelope
import app.moneytracker.core.budget.Figure
import app.moneytracker.core.budget.ReferenceEnvelope
import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.operation.DebtDirection
import app.moneytracker.core.model.payee.Payee
import app.moneytracker.core.model.payee.PayeeId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)
private val september = YearMonth(2026, 9)
private val october = YearMonth(2026, 10)

private val home = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000031"))
private val rent = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000032"))
private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000033"))
private val missing = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000034"))
private val uncategorized = CategoryId.UNCATEGORIZED
private val card = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))

private val categoryList = listOf(
    Category(uncategorized, null, "Uncategorized", CategoryKind.EXPENSE, false, true, null, null, null, meta),
    Category(home, null, "Home", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(rent, home, "Rent", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(food, null, "Food", CategoryKind.EXPENSE, true, false, null, null, null, meta),
)
private val accountList = listOf(
    Account(card, "Card", AccountType.CARD, AMD, true, false, Money(0, AMD), LocalDate(2026, 1, 1), null, null, meta),
)
private val names = BudgetNames(
    categories = mapOf(uncategorized to "Без категории", home to "Home", rent to "Rent", food to "Food"),
    accounts = mapOf(card to "Card"),
)

private val zero = Figure(Money(0, AMD), emptyList())
private val rentAllocation = Figure(
    Money(30_000, AMD),
    listOf(BreakdownLine.AllocationLine(rent, october, Money(30_000, AMD))),
)
private val free = Figure(
    Money(70_000, AMD),
    listOf(BreakdownLine.PreviousFreeLine(september, Money(70_000, AMD))),
)
private val activeOctober = BudgetMonth.Active(
    month = october,
    mainCurrency = AMD,
    startMonth = october,
    free = free,
    envelopes = listOf(
        Envelope(uncategorized, zero, zero, zero, zero, zero),
        Envelope(home, zero, zero, zero, zero, zero),
        Envelope(rent, zero, rentAllocation, zero, rentAllocation, zero),
        Envelope(food, zero, zero, zero, zero, zero),
    ),
    warnings = emptyList(),
)

private val uncategorizedUi = EnvelopeUi(uncategorized, "Без категории", null, false, true, zero, zero, zero, zero, zero, false, false)
private val homeUi = EnvelopeUi(home, "Home", null, false, false, zero, zero, zero, zero, zero, false, false)
private val rentUi = EnvelopeUi(rent, "Rent", home, false, false, zero, rentAllocation, zero, rentAllocation, zero, false, false)
private val rentBeforeStartUi = EnvelopeUi(rent, "Rent", home, false, false, null, rentAllocation, zero, null, null, false, false)
private val foodUi = EnvelopeUi(food, "Food", null, true, false, zero, zero, zero, zero, zero, false, false)

class BudgetUiMapperTest {

    @Test
    fun `WHEN active month mapped EXPECT envelopes grouped by top category without empty parent, uncategorized last and groups without subcategories marked`() {
        // Prepare
        val expected = BudgetUiState.Ready(
            month = october,
            startMonth = october,
            mainCurrency = AMD,
            isBeforeStart = false,
            free = free,
            groups = listOf(
                EnvelopeGroupUi(food, "Food", listOf(foodUi), hasSubcategories = false),
                EnvelopeGroupUi(home, "Home", listOf(rentUi), hasSubcategories = true),
                EnvelopeGroupUi(uncategorized, "Без категории", listOf(uncategorizedUi), hasSubcategories = false),
            ),
            envelopes = listOf(uncategorizedUi, homeUi, rentUi, foodUi),
            warnings = emptyList(),
            names = names,
        )

        // Do
        val actual = BudgetUiMapper.budget(BudgetSnapshot.Ready(activeOctober), categoryList, accountList)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month before start mapped EXPECT no free money and reference envelopes without remainders`() {
        // Prepare
        val month = BudgetMonth.BeforeStart(
            month = september,
            mainCurrency = AMD,
            startMonth = october,
            envelopes = listOf(ReferenceEnvelope(rent, rentAllocation, zero)),
            warnings = emptyList(),
        )
        val expected = BudgetUiState.Ready(
            month = september,
            startMonth = october,
            mainCurrency = AMD,
            isBeforeStart = true,
            free = null,
            groups = listOf(
                EnvelopeGroupUi(
                    home, "Home",
                    listOf(rentBeforeStartUi),
                    hasSubcategories = true,
                ),
            ),
            envelopes = listOf(rentBeforeStartUi),
            warnings = emptyList(),
            names = names,
        )

        // Do
        val actual = BudgetUiMapper.budget(BudgetSnapshot.Ready(month), categoryList, accountList)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget not configured EXPECT not configured state`() {
        // Prepare
        val expected = BudgetUiState.NotConfigured(missingMainCurrency = false, missingStartMonth = true)

        // Do
        val actual = BudgetUiMapper.budget(BudgetSnapshot.NotConfigured(false, true), categoryList, accountList)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope screen mapped EXPECT the envelope of that category`() {
        // Prepare
        val expected = EnvelopeUiState.Ready(october, AMD, false, rentUi, emptyList(), names)

        // Do
        val actual = BudgetUiMapper.envelope(BudgetSnapshot.Ready(activeOctober), rent, categoryList, accountList)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope screen opened for category without envelope in month EXPECT empty envelope`() {
        // Prepare
        val month = activeOctober.copy(envelopes = emptyList())
        val expected = EnvelopeUiState.Ready(october, AMD, false, homeUi, emptyList(), names)

        // Do
        val actual = BudgetUiMapper.envelope(BudgetSnapshot.Ready(month), home, categoryList, accountList)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope screen opened for unknown category EXPECT category not found`() {
        // Prepare
        val expected = EnvelopeUiState.CategoryNotFound

        // Do
        val actual = BudgetUiMapper.envelope(BudgetSnapshot.Ready(activeOctober), missing, categoryList, accountList)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN top category of a group holds money EXPECT its own envelope stays first in the group`() {
        // Prepare
        val homeWithMoney = Envelope(home, zero, rentAllocation.copy(lines = listOf(BreakdownLine.AllocationLine(home, october, Money(30_000, AMD)))), zero, rentAllocation, zero)
        val month = activeOctober.copy(envelopes = listOf(homeWithMoney, Envelope(rent, zero, rentAllocation, zero, rentAllocation, zero)))
        val expected = listOf(home, rent)

        // Do
        val state = BudgetUiMapper.budget(BudgetSnapshot.Ready(month), categoryList, accountList) as BudgetUiState.Ready
        val actual = state.groups.single().envelopes.map { it.categoryId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month mapped with its operations EXPECT notes with payee, counterparty and transfer accounts`() {
        // Prepare
        val shop = PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000041"))
        val friend = PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000042"))
        val savings = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
        val expenseId = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000101"))
        val debtId = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000102"))
        val transferId = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000103"))
        val day = LocalDate(2026, 10, 5)
        val operations = listOf(
            Operation(expenseId, day, OperationDetails.Expense(card, 100, food, shop), "  ", emptySet(), null, null, null, meta),
            Operation(debtId, day, OperationDetails.Debt(card, 100, DebtDirection.GIVEN, friend), "до зарплаты", emptySet(), null, null, null, meta),
            Operation(transferId, day, OperationDetails.Transfer(savings, 100, card, 100, null), null, emptySet(), null, null, null, meta),
        )
        val payees = listOf(Payee(shop, "Магазин", null, meta), Payee(friend, "Аня", null, meta))
        val expected = mapOf(
            expenseId to OperationNote("Магазин", null, null, null),
            debtId to OperationNote("Аня", "до зарплаты", null, null),
            transferId to OperationNote(null, null, savings, card),
        )

        // Do
        val state = BudgetUiMapper.budget(BudgetSnapshot.Ready(activeOctober), categoryList, accountList, operations, payees) as BudgetUiState.Ready
        val actual = state.names.operations

        // Check
        assertEquals(expected, actual)
    }
}
