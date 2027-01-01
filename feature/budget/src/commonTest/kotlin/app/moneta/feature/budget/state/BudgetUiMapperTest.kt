package app.moneta.feature.budget.state

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.Envelope
import app.moneta.core.budget.ExpectedIncome
import app.moneta.core.budget.ExpectedInflow
import app.moneta.core.budget.Figure
import app.moneta.core.budget.InflowSource
import app.moneta.core.budget.ReferenceEnvelope
import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.designsystem.mapping.categoryColorOf
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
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
    visuals = categoryList.associate { category -> category.id to categoryVisualOf(category, categoryList.associateBy { it.id }) },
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

private val salaryCategoryId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000035"))
private val salaryCategory = Category(salaryCategoryId, null, "Salary", CategoryKind.INCOME, false, false, null, "work", null, meta)
private val employer = PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000043"))
private val employerPayee = Payee(employer, "Employer", null, meta)
private val expectedDay = LocalDate(2026, 10, 25)
private val salaryOperation = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000201")), expectedDay,
    OperationDetails.Income(card, 850_000, salaryCategoryId, employer), null, emptySet(), null, null, null, meta,
)
private val salaryInflow = ExpectedInflow(
    salaryOperation,
    BreakdownLine.OperationLine(
        salaryOperation.id, expectedDay, OperationKind.INCOME, card, salaryCategoryId,
        Money(850_000, AMD), null, Money(850_000, AMD),
    ),
)
private val cashbackOperation = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000202")), expectedDay,
    OperationDetails.Income(card, 3_200, salaryCategoryId, null), null, emptySet(), null, null, null, meta,
)
private val cashbackInflow = ExpectedInflow(
    cashbackOperation,
    BreakdownLine.OperationLine(
        cashbackOperation.id, expectedDay, OperationKind.INCOME, card, salaryCategoryId,
        Money(3_200, AMD), null, Money(3_200, AMD),
    ),
)
private val salaryRule = RecurringOperation(
    RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000701")),
    OperationDetails.Income(card, 850_000, salaryCategoryId, employer), null,
    RecurrenceRule(expectedDay, null, PeriodUnit.MONTH, 1), null, meta,
)
private val rentRule = RecurringOperation(
    RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000702")),
    OperationDetails.Expense(card, 200_000, rent, null), null,
    RecurrenceRule(expectedDay, null, PeriodUnit.MONTH, 1), null, meta,
)
private val debtRule = RecurringOperation(
    RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000703")),
    OperationDetails.Debt(card, 5_000, DebtDirection.RECEIVED, employer), null,
    RecurrenceRule(expectedDay, null, PeriodUnit.MONTH, 1), null, meta,
)
private val friend = PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000044"))
private val friendPayee = Payee(friend, "Аня", null, meta)
private val savings = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
private val savingsAccount = Account(savings, "Savings", AccountType.DEPOSIT, AMD, false, false, Money(0, AMD), LocalDate(2026, 1, 1), null, null, meta)
private val transferOperation = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000203")), expectedDay,
    OperationDetails.Transfer(savings, 20_000, card, 20_000, null), null, emptySet(), null, null, null, meta,
)
private val debtOperation = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000204")), expectedDay,
    OperationDetails.Debt(card, 5_000, DebtDirection.RECEIVED, friend), null, emptySet(), null, null, null, meta,
)
private val transferDebtExpected = ExpectedIncome(
    listOf(transferOperation, debtOperation).map { operation ->
        ExpectedInflow(
            operation,
            BreakdownLine.OperationLine(
                operation.id, expectedDay, operation.details.kind, card, null,
                Money(if (operation === transferOperation) 20_000 else 5_000, AMD), null,
                Money(if (operation === transferOperation) 20_000 else 5_000, AMD),
            ),
        )
    },
    Money(25_000, AMD),
)
private val salaryExpected = ExpectedIncome(listOf(salaryInflow), Money(850_000, AMD))
private val cashbackExpected = ExpectedIncome(listOf(cashbackInflow), Money(3_200, AMD))
private val overspentOctober = activeOctober.copy(free = Figure(Money(-11_190, AMD), emptyList()))
private val emptyFreeOctober = activeOctober.copy(free = Figure(Money(0, AMD), emptyList()))
private val categoriesWithSalary = categoryList + salaryCategory

private val styledCategories = categoryList.map {
    when (it.id) {
        home -> it.copy(icon = "home", color = 2)
        rent -> it.copy(icon = null, color = 5)
        else -> it
    }
}

private val uncategorizedVisual = CategoryVisual("category", categoryColorOf(null, uncategorized))
private val homeVisual = CategoryVisual("category", categoryColorOf(null, home))
private val foodVisual = CategoryVisual("category", categoryColorOf(null, food))

private val noMoney = Money(0, AMD)
private val uncategorizedUi = EnvelopeUi(
    uncategorized, "Без категории", null, false, true, zero, zero, zero, zero, zero, false, false, uncategorizedVisual,
    covered = zero, groupReserve = noMoney,
)
private val homeUi = EnvelopeUi(
    home, "Home", null, false, false, zero, zero, zero, zero, zero, false, false, homeVisual,
    role = EnvelopeRole.Pool, groupName = "Home", covered = zero, groupReserve = noMoney,
)
private val rentUi = EnvelopeUi(
    rent, "Rent", home, false, false, zero, rentAllocation, zero, rentAllocation, zero, false, false, homeVisual,
    role = EnvelopeRole.Child, groupName = "Home", covered = zero, groupReserve = noMoney,
)
private val rentBeforeStartUi = EnvelopeUi(
    rent, "Rent", home, false, false, null, rentAllocation, zero, null, null, false, false, homeVisual,
    role = EnvelopeRole.Child, groupName = "Home",
)
private val foodUi = EnvelopeUi(
    food, "Food", null, true, false, zero, zero, zero, zero, zero, false, false, foodVisual,
    covered = zero, groupReserve = noMoney,
)
private val rentAllocated30 = Money(30_000, AMD)

private val intercom = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000036"))
private val treeCategories = categoryList + Category(intercom, home, "Intercom", CategoryKind.EXPENSE, false, false, null, null, null, meta)
private val treeSpendingLine = BreakdownLine.OperationLine(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000301")), LocalDate(2026, 10, 12), OperationKind.EXPENSE, card, rent,
    Money(95_000, AMD), null, Money(-95_000, AMD),
)
private val rentSpent = Figure(Money(-95_000, AMD), listOf(treeSpendingLine))
private val rentAllocated80 = Figure(Money(80_000, AMD), listOf(BreakdownLine.AllocationLine(rent, october, Money(80_000, AMD))))
private val homeAllocated50 = Figure(Money(50_000, AMD), listOf(BreakdownLine.AllocationLine(home, october, Money(50_000, AMD))))
private val intercomAllocated = Figure(Money(10_000, AMD), listOf(BreakdownLine.AllocationLine(intercom, october, Money(10_000, AMD))))
private val intercomLeft = Figure(Money(5_000, AMD), emptyList())

private fun treeMonth(rentAvailable: Long, rentCovered: Long, homeAvailable: Long) = BudgetMonth.Active(
    month = october,
    mainCurrency = AMD,
    startMonth = october,
    free = free,
    envelopes = listOf(
        Envelope(
            home, zero, homeAllocated50, zero, Figure(Money(homeAvailable, AMD), emptyList()), zero,
            covered = Figure(Money(-rentCovered, AMD), listOf(BreakdownLine.CoveredChildLine(home, rent, october, Money(-rentCovered, AMD)))),
        ),
        Envelope(
            rent, zero, rentAllocated80, rentSpent, Figure(Money(rentAvailable, AMD), emptyList()), zero,
            covered = Figure(Money(rentCovered, AMD), listOf(BreakdownLine.CoveredFromGroupLine(rent, home, october, Money(rentCovered, AMD)))),
        ),
        Envelope(intercom, zero, intercomAllocated, zero, intercomLeft, zero),
    ),
    warnings = emptyList(),
)

private val uncategorizedAllocation = Figure(
    Money(4_000, AMD),
    listOf(BreakdownLine.AllocationLine(uncategorized, october, Money(4_000, AMD))),
)
private val minus = Figure(Money(-7_000, AMD), emptyList())
private val overspentEnvelopesOctober = activeOctober.copy(
    envelopes = listOf(
        Envelope(uncategorized, zero, zero, minus, minus, zero),
        Envelope(home, zero, zero, zero, zero, zero),
        Envelope(rent, zero, rentAllocation, zero, rentAllocation, zero),
        Envelope(food, zero, zero, minus, minus, zero),
    ),
)
private val uncategorizedLines = listOf(
    BreakdownLine.OperationLine(
        OperationId(Uuid.parse("00000000-0000-0000-0000-000000000401")), LocalDate(2026, 10, 3), OperationKind.EXPENSE, card, null,
        Money(10_000, AMD), null, Money(-10_000, AMD),
    ),
    BreakdownLine.OperationLine(
        OperationId(Uuid.parse("00000000-0000-0000-0000-000000000402")), LocalDate(2026, 10, 2), OperationKind.EXPENSE, card, null,
        Money(2_500, AMD), null, Money(-2_500, AMD),
    ),
)

class BudgetUiMapperTest {

    @Test
    fun `WHEN active month mapped EXPECT envelopes grouped by top category without the parent's own envelope empty uncategorized hidden and groups without subcategories marked`() {
        // Prepare
        val expected = BudgetUiState.Ready(
            month = october,
            startMonth = october,
            mainCurrency = AMD,
            isBeforeStart = false,
            free = free,
            groups = listOf(
                EnvelopeGroupUi(food, "Food", listOf(foodUi), false, foodVisual, noMoney, noMoney, noMoney, noMoney, emptyList(), noMoney),
                EnvelopeGroupUi(home, "Home", listOf(rentUi), true, homeVisual, rentAllocated30, rentAllocated30, noMoney, noMoney, emptyList(), noMoney, own = homeUi),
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
                EnvelopeGroupUi(home, "Home", listOf(rentBeforeStartUi), true, homeVisual, null, rentAllocated30, noMoney, noMoney, emptyList(), noMoney),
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
    fun `WHEN a subcategory has no icon and its own colour EXPECT the envelope draws the parent's icon and colour`() {
        // Prepare
        val expected = rentUi.copy(visual = CategoryVisual("home", CategoryColor.Ochre))

        // Do
        val actual = (BudgetUiMapper.envelope(BudgetSnapshot.Ready(activeOctober), rent, styledCategories, accountList) as EnvelopeUiState.Ready).envelope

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
    fun `WHEN top category of a group holds money EXPECT its own envelope is the group's own and not in the list`() {
        // Prepare
        val homeWithMoney = Envelope(home, zero, rentAllocation.copy(lines = listOf(BreakdownLine.AllocationLine(home, october, Money(30_000, AMD)))), zero, rentAllocation, zero)
        val month = activeOctober.copy(envelopes = listOf(homeWithMoney, Envelope(rent, zero, rentAllocation, zero, rentAllocation, zero)))
        val expected = listOf(rent) to home

        // Do
        val state = BudgetUiMapper.budget(BudgetSnapshot.Ready(month), categoryList, accountList) as BudgetUiState.Ready
        val group = state.groups.single()
        val actual = group.envelopes.map { it.categoryId } to group.own?.categoryId

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month mapped with its operations EXPECT notes with payee counterparty and transfer accounts`() {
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

    @Test
    fun `WHEN operation has an original amount EXPECT note with the purchase amount`() {
        // Prepare
        val expenseId = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000111"))
        val usd = CurrencyCode("USD")
        val operations = listOf(
            Operation(
                expenseId, LocalDate(2026, 10, 5),
                OperationDetails.Expense(card, 972_500, food, null, Money(2_500, usd), ConversionSource.BANK_NONCASH),
                null, emptySet(), null, null, null, meta,
            ),
        )
        val expected = mapOf(expenseId to OperationNote(null, null, null, null, Money(2_500, usd)))

        // Do
        val state = BudgetUiMapper.budget(BudgetSnapshot.Ready(activeOctober), categoryList, accountList, operations, emptyList()) as BudgetUiState.Ready
        val actual = state.names.operations

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN free money is negative and income is expected EXPECT only the total and the rows without a verdict`() {
        // Prepare
        val expected = ExpectedIncomeUi(
            total = Money(850_000, AMD),
            rows = listOf(
                ExpectedRowUi(salaryOperation.id, "Salary", "Employer · Card", "work", expectedDay, Money(850_000, AMD)),
            ),
        )

        // Do
        val state = BudgetUiMapper.budget(
            BudgetSnapshot.Ready(overspentOctober, salaryExpected), categoriesWithSalary, accountList, emptyList(), listOf(employerPayee),
        ) as BudgetUiState.Ready
        val actual = state.expected

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing is expected EXPECT no expected income`() {
        // Prepare
        val expected: ExpectedIncomeUi? = null

        // Do
        val state = BudgetUiMapper.budget(BudgetSnapshot.Ready(overspentOctober), categoryList, accountList) as BudgetUiState.Ready
        val actual = state.expected

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is before the budget start EXPECT no expected income`() {
        // Prepare
        val beforeStart = BudgetMonth.BeforeStart(
            month = september,
            mainCurrency = AMD,
            startMonth = october,
            envelopes = emptyList(),
            warnings = emptyList(),
        )
        val expected: ExpectedIncomeUi? = null

        // Do
        val state = BudgetUiMapper.budget(
            BudgetSnapshot.Ready(beforeStart, salaryExpected), categoriesWithSalary, accountList,
        ) as BudgetUiState.Ready
        val actual = state.expected

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income is expected EXPECT the rest of the state is the same as without it`() {
        // Prepare
        val operations = listOf(salaryOperation)
        val payees = listOf(employerPayee)
        val expected = BudgetUiMapper.budget(
            BudgetSnapshot.Ready(overspentOctober, ExpectedIncome.NONE), categoriesWithSalary, accountList, operations, payees,
        )

        // Do
        val withExpected = BudgetUiMapper.budget(
            BudgetSnapshot.Ready(overspentOctober, salaryExpected), categoriesWithSalary, accountList, operations, payees,
        ) as BudgetUiState.Ready
        val actual = withExpected.copy(expected = null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a transfer and a received debt without category are expected EXPECT their titles captions and icons`() {
        // Prepare
        val expected = listOf(
            ExpectedRowUi(transferOperation.id, "Перевод с «Savings»", "Card", "currency_exchange", expectedDay, Money(20_000, AMD)),
            ExpectedRowUi(debtOperation.id, "Вернул долг: Аня", "Card", "handshake", expectedDay, Money(5_000, AMD)),
        )

        // Do
        val state = BudgetUiMapper.budget(
            BudgetSnapshot.Ready(overspentOctober, transferDebtExpected), categoryList, accountList + savingsAccount,
            emptyList(), listOf(friendPayee),
        ) as BudgetUiState.Ready
        val actual = state.expected?.rows

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income is expected to a subcategory without icon EXPECT the row icon is the parent's`() {
        // Prepare
        val bonusId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000036"))
        val bonus = Category(bonusId, salaryCategoryId, "Bonus", CategoryKind.INCOME, false, false, null, null, null, meta)
        val operation = salaryOperation.copy(details = OperationDetails.Income(card, 850_000, bonusId, employer))
        val inflow = ExpectedInflow(operation, (salaryInflow.line as BreakdownLine.OperationLine).copy(categoryId = bonusId))
        val expected = "work"

        // Do
        val state = BudgetUiMapper.budget(
            BudgetSnapshot.Ready(overspentOctober, ExpectedIncome(listOf(inflow), Money(850_000, AMD))), categoriesWithSalary + bonus,
            accountList, emptyList(), listOf(employerPayee),
        ) as BudgetUiState.Ready
        val actual = state.expected?.rows?.single()?.icon

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income without category is expected from a payee EXPECT the payee as the title kept as it is`() {
        // Prepare
        val operation = salaryOperation.copy(details = OperationDetails.Income(card, 850_000, null, employer))
        val inflow = ExpectedInflow(operation, (salaryInflow.line as BreakdownLine.OperationLine).copy(categoryId = null))
        val expected = ExpectedRowUi(operation.id, "Employer", "Card", "payments", expectedDay, Money(850_000, AMD), titleIsPhrase = false)

        // Do
        val state = BudgetUiMapper.budget(
            BudgetSnapshot.Ready(overspentOctober, ExpectedIncome(listOf(inflow), Money(850_000, AMD))),
            categoryList, accountList, emptyList(), listOf(employerPayee),
        ) as BudgetUiState.Ready
        val actual = state.expected?.rows?.single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income is expected from a recurring rule EXPECT the row of the same income with the rule and without operation`() {
        // Prepare
        val operationRow = (BudgetUiMapper.budget(
            BudgetSnapshot.Ready(overspentOctober, salaryExpected), categoriesWithSalary, accountList, listOf(salaryOperation),
            listOf(employerPayee),
        ) as BudgetUiState.Ready).expected?.rows?.single()
        val inflow = ExpectedInflow(
            InflowSource.FromRecurring(salaryRule, expectedDay),
            BreakdownLine.ExpectedRecurringLine(salaryRule.id, expectedDay, Money(850_000, AMD), null, Money(850_000, AMD)),
            due = true,
        )
        val expected = operationRow?.copy(operationId = null, recurringId = salaryRule.id, overdue = true)

        // Do
        val state = BudgetUiMapper.budget(
            BudgetSnapshot.Ready(overspentOctober, ExpectedIncome(listOf(inflow), Money(850_000, AMD))),
            categoriesWithSalary, accountList, emptyList(), listOf(employerPayee),
        ) as BudgetUiState.Ready
        val actual = state.expected?.rows?.single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope is mapped with recurring rules EXPECT the account of the rule in the names`() {
        // Prepare
        val expected = card

        // Do
        val state = BudgetUiMapper.envelope(
            BudgetSnapshot.Ready(activeOctober), rent, categoryList, accountList, emptyList(), emptyList(), listOf(rentRule),
        ) as EnvelopeUiState.Ready
        val actual = state.names.recurring[rentRule.id]?.accountId

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory overspending is covered EXPECT group available is own envelope plus subcategories`() {
        // Prepare: own 35 000 after giving 15 000, rent 0, intercom 5 000
        val expected = Money(40_000, AMD)

        // Do
        val state = BudgetUiMapper.budget(BudgetSnapshot.Ready(treeMonth(0, 15_000, 35_000)), treeCategories, accountList) as BudgetUiState.Ready
        val actual = state.groups.first { it.categoryId == home }.available

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory overspending is not covered to the end EXPECT group available negative and subcategory uncovered`() {
        // Prepare: own 0 after giving 5 000, rent −10 000, intercom 5 000
        val expected = listOf(Money(-5_000, AMD), listOf(rent))

        // Do
        val state = BudgetUiMapper.budget(BudgetSnapshot.Ready(treeMonth(-10_000, 5_000, 0)), treeCategories, accountList) as BudgetUiState.Ready
        val group = state.groups.first { it.categoryId == home }
        val actual = listOf(group.available, group.uncovered.map { it.categoryId })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN group mapped EXPECT spent allocated and covered totals of the whole group`() {
        // Prepare
        val expected = listOf(Money(95_000, AMD), Money(140_000, AMD), Money(15_000, AMD))

        // Do
        val state = BudgetUiMapper.budget(BudgetSnapshot.Ready(treeMonth(0, 15_000, 35_000)), treeCategories, accountList) as BudgetUiState.Ready
        val group = state.groups.first { it.categoryId == home }
        val actual = listOf(group.spent, group.allocated, group.coveredTotal)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN own envelope of a group has money EXPECT it carries the parent's name and only subcategories are listed`() {
        // Prepare
        val expected = listOf("Home" to EnvelopeRole.Pool) to listOf("Intercom" to EnvelopeRole.Child, "Rent" to EnvelopeRole.Child)

        // Do
        val state = BudgetUiMapper.budget(BudgetSnapshot.Ready(treeMonth(0, 15_000, 35_000)), treeCategories, accountList) as BudgetUiState.Ready
        val group = state.groups.first { it.categoryId == home }
        val actual = listOfNotNull(group.own).map { it.name to it.role } to group.envelopes.map { it.name to it.role }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN own envelope of a group is empty EXPECT it is not in the list but is the group's own and kept among envelopes`() {
        // Prepare
        val expected = listOf(listOf(rent), home, true)

        // Do
        val state = BudgetUiMapper.budget(BudgetSnapshot.Ready(activeOctober), categoryList, accountList) as BudgetUiState.Ready
        val group = state.groups.first { it.categoryId == home }
        val actual = listOf(group.envelopes.map { it.categoryId }, group.own?.categoryId, state.envelopes.any { it.categoryId == home })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category has no subcategories EXPECT plain envelope with its own name`() {
        // Prepare
        val expected = EnvelopeRole.Plain to "Food"

        // Do
        val state = BudgetUiMapper.budget(BudgetSnapshot.Ready(activeOctober), categoryList, accountList) as BudgetUiState.Ready
        val envelope = state.envelopes.first { it.categoryId == food }
        val actual = envelope.role to envelope.name

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money was allocated to uncategorized EXPECT its group is shown so the money can be moved out`() {
        // Prepare
        val month = activeOctober.copy(
            envelopes = activeOctober.envelopes.map {
                if (it.categoryId == uncategorized) Envelope(uncategorized, zero, uncategorizedAllocation, zero, uncategorizedAllocation, zero) else it
            },
        )
        val expected = true

        // Do
        val state = BudgetUiMapper.budget(BudgetSnapshot.Ready(month), categoryList, accountList) as BudgetUiState.Ready
        val actual = state.groups.any { it.categoryId == uncategorized }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money is carried over to uncategorized without allocation this month EXPECT its group is shown`() {
        // Prepare
        val carried = Figure(Money(2_000, AMD), emptyList())
        val month = activeOctober.copy(
            envelopes = activeOctober.envelopes.map {
                if (it.categoryId == uncategorized) Envelope(uncategorized, carried, zero, zero, carried, zero) else it
            },
        )
        val expected = true

        // Do
        val state = BudgetUiMapper.budget(BudgetSnapshot.Ready(month), categoryList, accountList) as BudgetUiState.Ready
        val actual = state.groups.any { it.categoryId == uncategorized }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelopes are in minus EXPECT overspent lists them without uncategorized`() {
        // Prepare
        val expected = listOf(food)

        // Do
        val state = BudgetUiMapper.budget(BudgetSnapshot.Ready(overspentEnvelopesOctober), categoryList, accountList) as BudgetUiState.Ready
        val actual = state.overspent.map { it.categoryId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations without category were spent EXPECT their count and total as a positive sum`() {
        // Prepare
        val expected = UncategorizedUi(2, Money(12_500, AMD))

        // Do
        val state = BudgetUiMapper.budget(
            BudgetSnapshot.Ready(activeOctober, uncategorized = uncategorizedLines), categoryList, accountList,
        ) as BudgetUiState.Ready
        val actual = state.uncategorized

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing is spent without category EXPECT no uncategorized summary`() {
        // Prepare
        val expected: UncategorizedUi? = null

        // Do
        val state = BudgetUiMapper.budget(BudgetSnapshot.Ready(activeOctober), categoryList, accountList) as BudgetUiState.Ready
        val actual = state.uncategorized

        // Check
        assertEquals(expected, actual)
    }
}
