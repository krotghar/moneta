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
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.rate.ExchangeRate
import app.moneta.core.model.rate.ExchangeRateId
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)

private val september = YearMonth(2026, 9)
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)
private val accountsStart = LocalDate(2026, 1, 1)

private val card = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val cash = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
private val usdCard = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000013"))
private val deposit = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000014"))
private val usdCash = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000015"))
private val newCard = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000016"))

private val cardAccount = Account(card, "Card", AccountType.CARD, AMD, true, false, Money(100_000, AMD), accountsStart, null, null, meta)
private val cashAccount = Account(cash, "Cash", AccountType.CASH, AMD, true, false, Money(0, AMD), accountsStart, null, null, meta)
private val usdCardAccount = Account(usdCard, "USD card", AccountType.CARD, USD, true, false, Money(0, USD), accountsStart, null, null, meta)
private val depositAccount = Account(deposit, "Deposit", AccountType.DEPOSIT, AMD, false, false, Money(500_000, AMD), accountsStart, null, null, meta)
private val usdCashAccount = Account(usdCash, "USD cash", AccountType.CASH, USD, false, false, Money(0, USD), accountsStart, null, null, meta)
private val newCardAccount = Account(newCard, "New card", AccountType.CARD, AMD, true, false, Money(60_000, AMD), LocalDate(2026, 11, 10), null, null, meta)
private val cashOutOfBudget = cashAccount.copy(inBudget = false)

private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000031"))
private val rent = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000032"))
private val salary = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000033"))
private val oldHobby = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000034"))
private val oldGifts = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000035"))
private val uncategorized = CategoryId.UNCATEGORIZED

private val categoryList = listOf(
    Category(uncategorized, null, "Uncategorized", CategoryKind.EXPENSE, false, true, null, null, null, meta),
    Category(food, null, "Food", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(rent, null, "Rent", CategoryKind.BOTH, false, false, null, null, null, meta),
    Category(salary, null, "Salary", CategoryKind.INCOME, false, false, null, null, null, meta),
    Category(oldHobby, null, "Old hobby", CategoryKind.EXPENSE, true, false, null, null, null, meta),
    Category(oldGifts, null, "Old gifts", CategoryKind.EXPENSE, true, false, null, null, null, meta),
)

private val counterparty = PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000041"))
private val rentRule = RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000051"))

private val septemberFoodExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000101")), LocalDate(2026, 9, 20),
    OperationDetails.Expense(card, 30_000, food, null), null, emptySet(), null, null, null, meta,
)
private val octoberSalary = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000102")), LocalDate(2026, 10, 5),
    OperationDetails.Income(card, 300_000, salary, null), null, emptySet(), null, null, null, meta,
)
private val octoberFoodExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000103")), LocalDate(2026, 10, 7),
    OperationDetails.Expense(card, 120_000, food, null), null, emptySet(), null, null, null, meta,
)
private val octoberRentExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000104")), LocalDate(2026, 10, 8),
    OperationDetails.Expense(cash, 160_000, rent, null), null, emptySet(), null, null, null, meta,
)
private val octoberFromDeposit = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000105")), LocalDate(2026, 10, 9),
    OperationDetails.Transfer(deposit, 50_000, card, 50_000, null), null, emptySet(), null, null, null, meta,
)
private val octoberToDepositUncategorized = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000106")), LocalDate(2026, 10, 10),
    OperationDetails.Transfer(card, 20_000, deposit, 20_000, null), null, emptySet(), null, null, null, meta,
)
private val octoberToDepositFood = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000107")), LocalDate(2026, 10, 11),
    OperationDetails.Transfer(card, 15_000, deposit, 15_000, food), null, emptySet(), null, null, null, meta,
)
private val octoberCardToCash = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000108")), LocalDate(2026, 10, 12),
    OperationDetails.Transfer(card, 40_000, cash, 40_000, null), null, emptySet(), null, null, null, meta,
)
private val octoberUncategorizedExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000109")), LocalDate(2026, 10, 13),
    OperationDetails.Expense(card, 7_000, null, null), null, emptySet(), null, null, null, meta,
)
private val octoberDebtGiven = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000110")), LocalDate(2026, 10, 14),
    OperationDetails.Debt(card, 25_000, DebtDirection.GIVEN, counterparty), null, emptySet(), null, null, null, meta,
)
private val octoberDebtGivenFromFood = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000150")), LocalDate(2026, 10, 14),
    OperationDetails.Debt(card, 25_000, DebtDirection.GIVEN, counterparty, food), null, emptySet(), null, null, null, meta,
)
private val octoberDebtReceived = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000111")), LocalDate(2026, 10, 15),
    OperationDetails.Debt(card, 9_000, DebtDirection.RECEIVED, counterparty), null, emptySet(), null, null, null, meta,
)
private val octoberUsdFoodExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000112")), LocalDate(2026, 10, 15),
    OperationDetails.Expense(usdCard, 1_000, food, null), null, emptySet(), null, null, null, meta,
)
private val octoberUsdCardToDeposit = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000113")), LocalDate(2026, 10, 16),
    OperationDetails.Transfer(usdCard, 1_000, deposit, 395_000, food), null, emptySet(), null, null, null, meta,
)
private val octoberUsdCashToCard = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000114")), LocalDate(2026, 10, 17),
    OperationDetails.Transfer(usdCash, 10_000, card, 3_900_000, null), null, emptySet(), null, null, null, meta,
)
private val octoberDepositIncome = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000115")), LocalDate(2026, 10, 18),
    OperationDetails.Income(deposit, 5_000, salary, null), null, emptySet(), null, null, null, meta,
)
private val octoberCashSalary = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000116")), LocalDate(2026, 10, 19),
    OperationDetails.Income(cash, 300_000, salary, null), null, emptySet(), null, null, null, meta,
)
private val octoberOldHobbyExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000117")), LocalDate(2026, 10, 20),
    OperationDetails.Expense(card, 3_000, oldHobby, null), null, emptySet(), null, null, null, meta,
)
private val novemberSalary = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000118")), LocalDate(2026, 11, 5),
    OperationDetails.Income(card, 250_000, salary, null), null, emptySet(), null, null, null, meta,
)
private val novemberFoodExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000119")), LocalDate(2026, 11, 7),
    OperationDetails.Expense(card, 100_000, food, null), null, emptySet(), null, null, null, meta,
)
private val octoberSmallFoodExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000120")), LocalDate(2026, 10, 21),
    OperationDetails.Expense(card, 20_000, food, null), null, emptySet(), null, null, null, meta,
)
private val octoberBigFoodExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000121")), LocalDate(2026, 10, 22),
    OperationDetails.Expense(card, 25_000, food, null), null, emptySet(), null, null, null, meta,
)

private val octoberFoodRefund = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000122")), LocalDate(2026, 10, 23),
    OperationDetails.Income(card, 5_000, food, null), null, emptySet(), null, null, null, meta,
)
private val octoberRentIncome = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000123")), LocalDate(2026, 10, 24),
    OperationDetails.Income(card, 8_000, rent, null), null, emptySet(), null, null, null, meta,
)

private val septemberSalary = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000124")), LocalDate(2026, 9, 1),
    OperationDetails.Income(card, 10_000, salary, null), null, emptySet(), null, null, null, meta,
)
private val septemberDebtReceived = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000125")), LocalDate(2026, 9, 2),
    OperationDetails.Debt(card, 3_000, DebtDirection.RECEIVED, counterparty), null, emptySet(), null, null, null, meta,
)
private val septemberDebtGiven = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000126")), LocalDate(2026, 9, 3),
    OperationDetails.Debt(card, 2_000, DebtDirection.GIVEN, counterparty), null, emptySet(), null, null, null, meta,
)
private val septemberFromDeposit = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000127")), LocalDate(2026, 9, 4),
    OperationDetails.Transfer(deposit, 5_000, card, 5_000, null), null, emptySet(), null, null, null, meta,
)
private val septemberCardToCash = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000128")), LocalDate(2026, 9, 5),
    OperationDetails.Transfer(card, 4_000, cash, 4_000, null), null, emptySet(), null, null, null, meta,
)
private val septemberUsdExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000129")), LocalDate(2026, 9, 6),
    OperationDetails.Expense(usdCard, 500, food, null), null, emptySet(), null, null, null, meta,
)
private val novemberUsdExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000130")), LocalDate(2026, 11, 6),
    OperationDetails.Expense(usdCard, 700, food, null), null, emptySet(), null, null, null, meta,
)
private val salaryOnDecember25 = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000131")), LocalDate(2026, 12, 25),
    OperationDetails.Income(card, 110_000, salary, null), null, emptySet(), null, null, null, meta,
)
private val decemberFoodUsd = BudgetAllocation(
    BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000210")), food, december, Money(100, USD), null, meta,
)

private val septemberFood40 = BudgetAllocation(
    BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000201")), food, september, Money(40_000, AMD), null, meta,
)
private val octoberFood200 = BudgetAllocation(
    BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000202")), food, october, Money(200_000, AMD), null, meta,
)
private val octoberRent150 = BudgetAllocation(
    BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000203")), rent, october, Money(150_000, AMD), null, meta,
)
private val novemberFood50 = BudgetAllocation(
    BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000204")), food, november, Money(50_000, AMD), null, meta,
)
private val octoberFood50 = BudgetAllocation(
    BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000205")), food, october, Money(50_000, AMD), null, meta,
)
private val octoberFood10 = BudgetAllocation(
    BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000206")), food, october, Money(10_000, AMD), null, meta,
)
private val novemberFoodMinus10 = BudgetAllocation(
    BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000207")), food, november, Money(-10_000, AMD), null, meta,
)
private val decemberFood40 = BudgetAllocation(
    BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000208")), food, december, Money(40_000, AMD), null, meta,
)
private val octoberRent50 = BudgetAllocation(
    BudgetAllocationId(Uuid.parse("00000000-0000-0000-0000-000000000209")), rent, october, Money(50_000, AMD), null, meta,
)

private val usdRateOctober1 = ExchangeRate(
    ExchangeRateId(Uuid.parse("00000000-0000-0000-0000-000000000301")), LocalDate(2026, 10, 1),
    USD, AMD, FixedDecimal.parse("400"), RateSource.CBA, meta,
)
private val usdRateOctober20 = ExchangeRate(
    ExchangeRateId(Uuid.parse("00000000-0000-0000-0000-000000000302")), LocalDate(2026, 10, 20),
    USD, AMD, FixedDecimal.parse("390"), RateSource.CBA, meta,
)
private val inverseUsdRateOctober1 = ExchangeRate(
    ExchangeRateId(Uuid.parse("00000000-0000-0000-0000-000000000303")), LocalDate(2026, 10, 1),
    AMD, USD, FixedDecimal.parse("0.0025"), RateSource.CBA, meta,
)

private val baseInput = BudgetInput(
    mainCurrency = AMD,
    startMonth = october,
    accounts = listOf(cardAccount, cashAccount, usdCardAccount, depositAccount, usdCashAccount),
    categories = categoryList,
    operations = emptyList(),
    allocations = emptyList(),
    rates = RateTable(emptyList(), AMD),
    today = LocalDate(2026, 12, 31),
)

private val cardOpening = BreakdownLine.OpeningBalanceLine(card, october.firstDay, Money(100_000, AMD), null, Money(100_000, AMD))

class BudgetCalculatorTest {

    @Test
    fun `WHEN income arrives on budget account EXPECT it is added to free money`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(octoberSalary))
        val expected = Figure(
            Money(400_000, AMD),
            listOf(
                cardOpening,
                BreakdownLine.OperationLine(
                    octoberSalary.id, octoberSalary.date, OperationKind.INCOME, card, salary,
                    Money(300_000, AMD), null, Money(300_000, AMD),
                ),
            ),
        )

        // Do
        val actual = (BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active).free

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income with expense category arrives EXPECT it refunds that envelope`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(octoberSmallFoodExpense, octoberFoodRefund))
        val expected = Figure(
            Money(-15_000, AMD),
            listOf(
                BreakdownLine.OperationLine(
                    octoberSmallFoodExpense.id, octoberSmallFoodExpense.date, OperationKind.EXPENSE, card, food,
                    Money(20_000, AMD), null, Money(-20_000, AMD),
                ),
                BreakdownLine.OperationLine(
                    octoberFoodRefund.id, octoberFoodRefund.date, OperationKind.INCOME, card, food,
                    Money(5_000, AMD), null, Money(5_000, AMD),
                ),
            ),
        )

        // Do
        val month = BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active
        val actual = month.envelopes.first { it.categoryId == food }.activity

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income with expense category arrives EXPECT free money is unchanged`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(octoberFoodRefund))
        val expected = Figure(Money(100_000, AMD), listOf(cardOpening))

        // Do
        val month = BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active
        val actual = month.free

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income with income-and-expense category arrives EXPECT it is added to free money`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(octoberRentIncome))
        val expected = Money(108_000, AMD)

        // Do
        val month = BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active
        val actual = month.free.total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income arrives on tracking account EXPECT free money is unchanged`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(octoberDepositIncome))
        val expected = Figure(Money(100_000, AMD), listOf(cardOpening))

        // Do
        val actual = (BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active).free

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget starts EXPECT free money opens with balances of budget accounts as separate lines`() {
        // Prepare
        val input = baseInput.copy(
            accounts = listOf(cardAccount, cashAccount.copy(startBalance = Money(-20_000, AMD)), depositAccount),
            operations = listOf(septemberFoodExpense),
            allocations = listOf(septemberFood40),
        )
        val expected = Figure(
            Money(50_000, AMD),
            listOf(
                BreakdownLine.OpeningBalanceLine(card, october.firstDay, Money(70_000, AMD), null, Money(70_000, AMD)),
                BreakdownLine.OpeningBalanceLine(cash, october.firstDay, Money(-20_000, AMD), null, Money(-20_000, AMD)),
            ),
        )

        // Do
        val actual = (BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active).free

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month before budget start shown EXPECT reference allocations and spending only`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(septemberFoodExpense), allocations = listOf(septemberFood40))
        val expected = BudgetMonth.BeforeStart(
            month = september,
            mainCurrency = AMD,
            startMonth = october,
            envelopes = listOf(
                ReferenceEnvelope(
                    categoryId = food,
                    allocated = Figure(
                        Money(40_000, AMD),
                        listOf(BreakdownLine.AllocationLine(food, september, Money(40_000, AMD))),
                    ),
                    activity = Figure(
                        Money(-30_000, AMD),
                        listOf(
                            BreakdownLine.OperationLine(
                                septemberFoodExpense.id, septemberFoodExpense.date, OperationKind.EXPENSE, card, food,
                                Money(30_000, AMD), null, Money(-30_000, AMD),
                            ),
                        ),
                    ),
                ),
            ),
            warnings = emptyList(),
        )

        // Do
        val actual = BudgetCalculator.calculate(input, october).month(september)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money transferred from tracking to budget account EXPECT it is added to free money`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(octoberFromDeposit))
        val expected = Figure(
            Money(150_000, AMD),
            listOf(
                cardOpening,
                BreakdownLine.OperationLine(
                    octoberFromDeposit.id, octoberFromDeposit.date, OperationKind.TRANSFER, card, null,
                    Money(50_000, AMD), null, Money(50_000, AMD),
                ),
            ),
        )

        // Do
        val actual = (BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active).free

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money allocated to envelope EXPECT it is taken from free money`() {
        // Prepare
        val input = baseInput.copy(allocations = listOf(octoberFood50))
        val expected = Figure(
            Money(50_000, AMD),
            listOf(cardOpening, BreakdownLine.AllocationLine(food, october, Money(-50_000, AMD))),
        )

        // Do
        val actual = (BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active).free

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope has allocation and spending EXPECT available is their difference with lines`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(octoberSmallFoodExpense), allocations = listOf(octoberFood50))
        val allocationLine = BreakdownLine.AllocationLine(food, october, Money(50_000, AMD))
        val spendingLine = BreakdownLine.OperationLine(
            octoberSmallFoodExpense.id, octoberSmallFoodExpense.date, OperationKind.EXPENSE, card, food,
            Money(20_000, AMD), null, Money(-20_000, AMD),
        )
        val expected = Envelope(
            categoryId = food,
            carryover = Figure(Money(0, AMD), emptyList()),
            allocated = Figure(Money(50_000, AMD), listOf(allocationLine)),
            activity = Figure(Money(-20_000, AMD), listOf(spendingLine)),
            available = Figure(Money(30_000, AMD), listOf(allocationLine, spendingLine)),
            expected = Figure(Money(0, AMD), emptyList()),
        )

        // Do
        val month = BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active
        val actual = month.envelopes.first { it.categoryId == food }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope has remainder at month end EXPECT it is carried over to next month`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(octoberSmallFoodExpense), allocations = listOf(octoberFood50))
        val expected = Figure(Money(30_000, AMD), listOf(BreakdownLine.CarryoverLine(food, october, Money(30_000, AMD))))

        // Do
        val month = BudgetCalculator.calculate(input, november).month(november) as BudgetMonth.Active
        val actual = month.envelopes.first { it.categoryId == food }.carryover

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope overspent EXPECT overspending is taken from free money of next month`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(octoberBigFoodExpense), allocations = listOf(octoberFood10))
        val expected = Figure(
            Money(75_000, AMD),
            listOf(
                BreakdownLine.PreviousFreeLine(october, Money(90_000, AMD)),
                BreakdownLine.OverspendingLine(food, october, Money(-15_000, AMD)),
            ),
        )

        // Do
        val month = BudgetCalculator.calculate(input, november).month(november) as BudgetMonth.Active
        val actual = month.free

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope overspent EXPECT free money of the same month is unchanged`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(octoberBigFoodExpense), allocations = listOf(octoberFood10))
        val expected = Figure(
            Money(90_000, AMD),
            listOf(cardOpening, BreakdownLine.AllocationLine(food, october, Money(-10_000, AMD))),
        )

        // Do
        val month = BudgetCalculator.calculate(input, november).month(october) as BudgetMonth.Active
        val actual = month.free

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope overspent EXPECT next month starts it from zero`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(octoberBigFoodExpense), allocations = listOf(octoberFood10))
        val expected = Figure(Money(0, AMD), emptyList())

        // Do
        val month = BudgetCalculator.calculate(input, november).month(november) as BudgetMonth.Active
        val actual = month.envelopes.first { it.categoryId == food }.available

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN negative allocation made EXPECT money returns from envelope to free money`() {
        // Prepare
        val input = baseInput.copy(allocations = listOf(octoberFood50, novemberFoodMinus10))
        val expected = Figure(
            Money(60_000, AMD),
            listOf(
                BreakdownLine.PreviousFreeLine(october, Money(50_000, AMD)),
                BreakdownLine.AllocationLine(food, november, Money(10_000, AMD)),
            ),
        )

        // Do
        val month = BudgetCalculator.calculate(input, november).month(november) as BudgetMonth.Active
        val actual = month.free

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN negative allocation made EXPECT envelope available decreases`() {
        // Prepare
        val input = baseInput.copy(allocations = listOf(octoberFood50, novemberFoodMinus10))
        val expected = Figure(
            Money(40_000, AMD),
            listOf(
                BreakdownLine.CarryoverLine(food, october, Money(50_000, AMD)),
                BreakdownLine.AllocationLine(food, november, Money(-10_000, AMD)),
            ),
        )

        // Do
        val month = BudgetCalculator.calculate(input, november).month(november) as BudgetMonth.Active
        val actual = month.envelopes.first { it.categoryId == food }.available

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income is dated later in the current month EXPECT free money excludes it until that date`() {
        // Prepare
        val input = baseInput.copy(
            startMonth = december,
            accounts = listOf(cardAccount),
            operations = listOf(salaryOnDecember25),
            allocations = listOf(decemberFood40),
            today = LocalDate(2026, 12, 1),
        )
        val expected = Money(100_000 - 40_000, AMD)

        // Do
        val month = BudgetCalculator.calculate(input, december).month(december) as BudgetMonth.Active
        val actual = month.free.total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money allocated to a later month EXPECT free money of current month already excludes it`() {
        // Prepare
        val input = baseInput.copy(allocations = listOf(decemberFood40))
        val expected = Figure(
            Money(60_000, AMD),
            listOf(cardOpening, BreakdownLine.FutureAllocationsLine(december, Money(-40_000, AMD))),
        )

        // Do
        val month = BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active
        val actual = month.free

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN later month with its allocation shown EXPECT allocation is a line of that month`() {
        // Prepare
        val input = baseInput.copy(allocations = listOf(decemberFood40))
        val expected = Figure(
            Money(60_000, AMD),
            listOf(
                BreakdownLine.PreviousFreeLine(november, Money(100_000, AMD)),
                BreakdownLine.AllocationLine(food, december, Money(-40_000, AMD)),
            ),
        )

        // Do
        val month = BudgetCalculator.calculate(input, december).month(december) as BudgetMonth.Active
        val actual = month.free

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense, transfer and given debt have no category EXPECT they go to uncategorized envelope`() {
        // Prepare
        val input = baseInput.copy(
            operations = listOf(octoberUncategorizedExpense, octoberToDepositUncategorized, octoberDebtGiven),
        )
        val expected = Figure(
            Money(-52_000, AMD),
            listOf(
                BreakdownLine.OperationLine(
                    octoberUncategorizedExpense.id, octoberUncategorizedExpense.date, OperationKind.EXPENSE, card, null,
                    Money(7_000, AMD), null, Money(-7_000, AMD),
                ),
                BreakdownLine.OperationLine(
                    octoberToDepositUncategorized.id, octoberToDepositUncategorized.date, OperationKind.TRANSFER, card,
                    null, Money(20_000, AMD), null, Money(-20_000, AMD),
                ),
                BreakdownLine.OperationLine(
                    octoberDebtGiven.id, octoberDebtGiven.date, OperationKind.DEBT, card, null,
                    Money(25_000, AMD), null, Money(-25_000, AMD),
                ),
            ),
        )

        // Do
        val month = BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active
        val actual = month.envelopes.first { it.categoryId == uncategorized }.activity

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN given debt has category EXPECT it is spending of that envelope`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(octoberDebtGivenFromFood))
        val expected = Figure(
            Money(-25_000, AMD),
            listOf(
                BreakdownLine.OperationLine(
                    octoberDebtGivenFromFood.id, octoberDebtGivenFromFood.date, OperationKind.DEBT, card, food,
                    Money(25_000, AMD), null, Money(-25_000, AMD),
                ),
            ),
        )

        // Do
        val month = BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active
        val actual = month.envelopes.first { it.categoryId == food }.activity

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN categorized transfer to tracking account made EXPECT it is spending of that envelope`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(octoberToDepositFood))
        val expected = Figure(
            Money(-15_000, AMD),
            listOf(
                BreakdownLine.OperationLine(
                    octoberToDepositFood.id, octoberToDepositFood.date, OperationKind.TRANSFER, card, food,
                    Money(15_000, AMD), null, Money(-15_000, AMD),
                ),
            ),
        )

        // Do
        val month = BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active
        val actual = month.envelopes.first { it.categoryId == food }.activity

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt received on budget account EXPECT it is added to free money`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(octoberDebtReceived))
        val expected = Figure(
            Money(109_000, AMD),
            listOf(
                cardOpening,
                BreakdownLine.OperationLine(
                    octoberDebtReceived.id, octoberDebtReceived.date, OperationKind.DEBT, card, null,
                    Money(9_000, AMD), null, Money(9_000, AMD),
                ),
            ),
        )

        // Do
        val month = BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active
        val actual = month.free

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money transferred between budget accounts EXPECT budget is unchanged`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(octoberCardToCash))
        val expected = BudgetCalculator.calculate(baseInput, october).month(october)

        // Do
        val actual = BudgetCalculator.calculate(input, october).month(october)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense in other currency EXPECT it is converted by the latest rate on or before its date`() {
        // Prepare
        val input = baseInput.copy(
            operations = listOf(octoberUsdFoodExpense),
            rates = RateTable(listOf(usdRateOctober20, usdRateOctober1), AMD),
        )
        val expected = Figure(
            Money(-400_000, AMD),
            listOf(
                BreakdownLine.OperationLine(
                    octoberUsdFoodExpense.id, octoberUsdFoodExpense.date, OperationKind.EXPENSE, usdCard, food,
                    Money(1_000, USD), FixedDecimal.parse("400"), Money(-400_000, AMD),
                ),
            ),
        )

        // Do
        val month = BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active
        val actual = month.envelopes.first { it.categoryId == food }.activity

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only rate from main currency stored EXPECT it is used inverted`() {
        // Prepare
        val input = baseInput.copy(
            operations = listOf(octoberUsdFoodExpense),
            rates = RateTable(listOf(inverseUsdRateOctober1), AMD),
        )
        val expected = Money(-400_000, AMD)

        // Do
        val month = BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active
        val actual = month.envelopes.first { it.categoryId == food }.activity.total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer to main currency account made from other currency EXPECT its own amount is used`() {
        // Prepare
        val input = baseInput.copy(
            operations = listOf(octoberUsdCardToDeposit),
            rates = RateTable(listOf(usdRateOctober1), AMD),
        )
        val expected = Figure(
            Money(-395_000, AMD),
            listOf(
                BreakdownLine.OperationLine(
                    octoberUsdCardToDeposit.id, octoberUsdCardToDeposit.date, OperationKind.TRANSFER, usdCard, food,
                    Money(1_000, USD), null, Money(-395_000, AMD),
                ),
            ),
        )

        // Do
        val month = BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active
        val actual = month.envelopes.first { it.categoryId == food }.activity

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money comes from other currency tracking account EXPECT received amount goes to free money`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(octoberUsdCashToCard))
        val expected = Money(4_000_000, AMD)

        // Do
        val month = BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active
        val actual = month.free.total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no rate for other currency expense EXPECT it is left out with a warning`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(octoberUsdFoodExpense))
        val expected = listOf<BudgetWarning>(
            BudgetWarning.MissingRateForOperation(octoberUsdFoodExpense.id, octoberUsdFoodExpense.date, USD),
        )

        // Do
        val month = BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active
        val actual = month.warnings

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account leaves budget EXPECT past months are recalculated without it`() {
        // Prepare
        val input = baseInput.copy(
            accounts = listOf(cardAccount, cashOutOfBudget, depositAccount),
            operations = listOf(octoberCashSalary),
        )
        val expected = Figure(Money(100_000, AMD), listOf(cardOpening))

        // Do
        val month = BudgetCalculator.calculate(input, november).month(october) as BudgetMonth.Active
        val actual = month.free

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget account opened after budget start EXPECT its start balance is a free money line of its month`() {
        // Prepare
        val input = baseInput.copy(accounts = listOf(cardAccount, newCardAccount))
        val expected = Figure(
            Money(160_000, AMD),
            listOf(
                BreakdownLine.PreviousFreeLine(october, Money(100_000, AMD)),
                BreakdownLine.AccountStartBalanceLine(
                    newCard, newCardAccount.startDate, Money(60_000, AMD), null, Money(60_000, AMD),
                ),
            ),
        )

        // Do
        val month = BudgetCalculator.calculate(input, november).month(november) as BudgetMonth.Active
        val actual = month.free

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN recurring expense expected EXPECT it is shown next to envelope and not counted`() {
        // Prepare
        val input = baseInput.copy(allocations = listOf(octoberRent50))
        val expectedRent = ExpectedRecurring(rentRule, rent, LocalDate(2026, 10, 25), Money(80_000, AMD))
        val allocationLine = BreakdownLine.AllocationLine(rent, october, Money(50_000, AMD))
        val expected = Envelope(
            categoryId = rent,
            carryover = Figure(Money(0, AMD), emptyList()),
            allocated = Figure(Money(50_000, AMD), listOf(allocationLine)),
            activity = Figure(Money(0, AMD), emptyList()),
            available = Figure(Money(50_000, AMD), listOf(allocationLine)),
            expected = Figure(
                Money(80_000, AMD),
                listOf(
                    BreakdownLine.ExpectedRecurringLine(
                        rentRule, expectedRent.date, Money(80_000, AMD), null, Money(80_000, AMD),
                    ),
                ),
            ),
        )

        // Do
        val month = BudgetCalculator.calculate(input, october).month(october, listOf(expectedRent)) as BudgetMonth.Active
        val actual = month.envelopes.first { it.categoryId == rent }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month shown EXPECT envelopes of active expense categories and of any category with money`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(octoberOldHobbyExpense))
        val expected = listOf(uncategorized, food, rent, oldHobby)

        // Do
        val month = BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active
        val actual = month.envelopes.map { it.categoryId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN months pass with income, spending and overspending EXPECT free plus envelopes equals budget balance`() {
        // Prepare
        val input = baseInput.copy(
            operations = listOf(
                septemberFoodExpense, octoberSalary, octoberFoodExpense, octoberRentExpense, octoberFromDeposit,
                octoberToDepositUncategorized, octoberCardToCash, novemberSalary, novemberFoodExpense,
            ),
            allocations = listOf(septemberFood40, octoberFood200, octoberRent150, novemberFood50),
        )
        // card 100 000 - 30 000 + 300 000 - 120 000 + 50 000 - 20 000 - 40 000 + 250 000 - 100 000,
        // cash 40 000 - 160 000
        val expected = Money(270_000, AMD)

        // Do
        val month = BudgetCalculator.calculate(input, november).month(november) as BudgetMonth.Active
        val actual = month.envelopes.fold(month.free.total) { sum, envelope -> sum + envelope.available.total }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money allocated to later months EXPECT free plus envelopes plus set aside equals budget balance`() {
        // Prepare
        val input = baseInput.copy(
            operations = listOf(octoberSalary, octoberSmallFoodExpense),
            allocations = listOf(octoberFood50, decemberFood40),
        )
        // card 100 000 + 300 000 - 20 000
        val expected = Money(380_000, AMD)

        // Do
        val month = BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active
        val setAside = month.free.lines.filterIsInstance<BreakdownLine.FutureAllocationsLine>()
            .fold(Money(0, AMD)) { sum, line -> sum - line.amount }
        val actual = month.envelopes.fold(month.free.total + setAside) { sum, envelope -> sum + envelope.available.total }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations happened before budget start EXPECT opening balances include all of them`() {
        // Prepare
        val input = baseInput.copy(
            accounts = listOf(cardAccount, cashAccount, depositAccount),
            operations = listOf(
                septemberSalary, septemberDebtReceived, septemberDebtGiven, septemberFromDeposit, septemberCardToCash,
            ),
        )
        val expected = Figure(
            Money(116_000, AMD),
            listOf(
                BreakdownLine.OpeningBalanceLine(card, october.firstDay, Money(112_000, AMD), null, Money(112_000, AMD)),
                BreakdownLine.OpeningBalanceLine(cash, october.firstDay, Money(4_000, AMD), null, Money(4_000, AMD)),
            ),
        )

        // Do
        val actual = (BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active).free

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget account in other currency at start EXPECT opening balance converted by rate of start day`() {
        // Prepare
        val input = baseInput.copy(
            accounts = listOf(usdCardAccount.copy(startBalance = Money(1_000, USD))),
            rates = RateTable(listOf(usdRateOctober1), AMD),
        )
        val expected = Figure(
            Money(400_000, AMD),
            listOf(
                BreakdownLine.OpeningBalanceLine(
                    usdCard, october.firstDay, Money(1_000, USD), FixedDecimal.parse("400"), Money(400_000, AMD),
                ),
            ),
        )

        // Do
        val actual = (BudgetCalculator.calculate(input, october).month(october) as BudgetMonth.Active).free

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no rate for opening balance in other currency EXPECT it is left out with a warning`() {
        // Prepare
        val input = baseInput.copy(accounts = listOf(usdCardAccount.copy(startBalance = Money(1_000, USD))))
        val expected = listOf<BudgetWarning>(BudgetWarning.MissingRateForBalance(usdCard, october.firstDay, USD))

        // Do
        val actual = BudgetCalculator.calculate(input, october).month(october).warnings

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rates missing before start, later in month and for later allocation EXPECT only those affecting the month`() {
        // Prepare
        val input = baseInput.copy(
            operations = listOf(septemberUsdExpense, octoberUsdFoodExpense, novemberUsdExpense),
            allocations = listOf(decemberFoodUsd),
        )
        val expected = listOf(
            BudgetWarning.MissingRateForOperation(octoberUsdFoodExpense.id, octoberUsdFoodExpense.date, USD),
            BudgetWarning.MissingRateForBalance(usdCard, october.firstDay, USD),
            BudgetWarning.MissingRateForAllocation(food, december, USD),
        )

        // Do
        val actual = BudgetCalculator.calculate(input, october).month(october).warnings

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expected recurring exceeds available EXPECT envelope flags it`() {
        // Prepare
        val input = baseInput.copy(allocations = listOf(octoberRent50))
        val expectedRent = ExpectedRecurring(rentRule, rent, LocalDate(2026, 10, 25), Money(80_000, AMD))
        val expected = true

        // Do
        val month = BudgetCalculator.calculate(input, october).month(october, listOf(expectedRent)) as BudgetMonth.Active
        val actual = month.envelopes.first { it.categoryId == rent }.expectedExceedsAvailable

        // Check
        assertEquals(expected, actual)
    }
}
