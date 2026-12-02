package app.moneta.core.budget

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountType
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
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.rate.ExchangeRate
import app.moneta.core.model.rate.ExchangeRateId
import app.moneta.core.model.rate.RateSource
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

private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)
private val accountsStart = LocalDate(2026, 1, 1)
private val today = LocalDate(2026, 11, 20)

private val card = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val cash = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
private val usdCard = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000013"))
private val deposit = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000014"))
private val usdCash = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000015"))

private val cardAccount = Account(card, "Card", AccountType.CARD, AMD, true, false, Money(100_000, AMD), accountsStart, null, null, meta)
private val cashAccount = Account(cash, "Cash", AccountType.CASH, AMD, true, false, Money(0, AMD), accountsStart, null, null, meta)
private val usdCardAccount = Account(usdCard, "USD card", AccountType.CARD, USD, true, false, Money(0, USD), accountsStart, null, null, meta)
private val depositAccount = Account(deposit, "Deposit", AccountType.DEPOSIT, AMD, false, false, Money(500_000, AMD), accountsStart, null, null, meta)
private val usdCashAccount = Account(usdCash, "USD cash", AccountType.CASH, USD, false, false, Money(0, USD), accountsStart, null, null, meta)

private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000031"))
private val rent = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000032"))
private val salary = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000033"))

private val categoryList = listOf(
    Category(CategoryId.UNCATEGORIZED, null, "Uncategorized", CategoryKind.EXPENSE, false, true, null, null, null, meta),
    Category(food, null, "Food", CategoryKind.EXPENSE, false, false, null, null, null, meta),
    Category(rent, null, "Rent", CategoryKind.BOTH, false, false, null, null, null, meta),
    Category(salary, null, "Salary", CategoryKind.INCOME, false, false, null, null, null, meta),
)

private val counterparty = PayeeId(Uuid.parse("00000000-0000-0000-0000-000000000041"))

private val salaryToday = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000501")), LocalDate(2026, 11, 20),
    OperationDetails.Income(card, 10_000, salary, null), null, emptySet(), null, null, null, meta,
)
private val salaryTomorrow = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000502")), LocalDate(2026, 11, 21),
    OperationDetails.Income(card, 10_000, salary, null), null, emptySet(), null, null, null, meta,
)
private val salaryOnLastDay = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000503")), LocalDate(2026, 11, 30),
    OperationDetails.Income(card, 10_000, salary, null), null, emptySet(), null, null, null, meta,
)
private val salaryOnFirstOfDecember = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000504")), LocalDate(2026, 12, 1),
    OperationDetails.Income(card, 10_000, salary, null), null, emptySet(), null, null, null, meta,
)
private val salaryOnDecember25 = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000505")), LocalDate(2026, 12, 25),
    OperationDetails.Income(card, 10_000, salary, null), null, emptySet(), null, null, null, meta,
)
private val salaryOnJanuary1 = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000506")), LocalDate(2027, 1, 1),
    OperationDetails.Income(card, 10_000, salary, null), null, emptySet(), null, null, null, meta,
)
private val depositIncome = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000507")), LocalDate(2026, 11, 25),
    OperationDetails.Income(deposit, 10_000, salary, null), null, emptySet(), null, null, null, meta,
)
private val uncategorizedIncome = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000508")), LocalDate(2026, 11, 25),
    OperationDetails.Income(card, 6_000, null, null), null, emptySet(), null, null, null, meta,
)
private val rentIncome = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000509")), LocalDate(2026, 11, 25),
    OperationDetails.Income(card, 8_000, rent, null), null, emptySet(), null, null, null, meta,
)
private val foodRefund = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000510")), LocalDate(2026, 11, 25),
    OperationDetails.Income(card, 5_000, food, null), null, emptySet(), null, null, null, meta,
)
private val debtReceived = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000511")), LocalDate(2026, 11, 25),
    OperationDetails.Debt(card, 3_000, DebtDirection.RECEIVED, counterparty), null, emptySet(), null, null, null, meta,
)
private val debtGiven = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000512")), LocalDate(2026, 11, 25),
    OperationDetails.Debt(card, 2_000, DebtDirection.GIVEN, counterparty), null, emptySet(), null, null, null, meta,
)
private val fromDeposit = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000513")), LocalDate(2026, 11, 25),
    OperationDetails.Transfer(deposit, 7_000, card, 7_000, null), null, emptySet(), null, null, null, meta,
)
private val depositToUsdCard = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000514")), LocalDate(2026, 11, 25),
    OperationDetails.Transfer(deposit, 390_000, usdCard, 1_000, null), null, emptySet(), null, null, null, meta,
)
private val usdCashToCard = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000515")), LocalDate(2026, 11, 25),
    OperationDetails.Transfer(usdCash, 10_000, card, 3_900_000, null), null, emptySet(), null, null, null, meta,
)
private val cardToCash = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000516")), LocalDate(2026, 11, 25),
    OperationDetails.Transfer(card, 4_000, cash, 4_000, null), null, emptySet(), null, null, null, meta,
)
private val cardToDeposit = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000517")), LocalDate(2026, 11, 25),
    OperationDetails.Transfer(card, 4_000, deposit, 4_000, null), null, emptySet(), null, null, null, meta,
)
private val foodExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000518")), LocalDate(2026, 11, 25),
    OperationDetails.Expense(card, 2_000, food, null), null, emptySet(), null, null, null, meta,
)
private val usdIncome = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000519")), LocalDate(2026, 11, 25),
    OperationDetails.Income(usdCard, 1_000, salary, null), null, emptySet(), null, null, null, meta,
)
private val laterIncome = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000520")), LocalDate(2026, 11, 28),
    OperationDetails.Income(card, 4_000, salary, null), null, emptySet(), null, null, null, meta,
)
private val earlierIncome = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000521")), LocalDate(2026, 11, 22),
    OperationDetails.Income(card, 4_000, salary, null), null, emptySet(), null, null, null, meta,
)

private val cashbackToday = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000522")), LocalDate(2026, 11, 25),
    OperationDetails.Income(card, 200_000, salary, null), null, emptySet(), null, null, null, meta,
)
private val bigSalarySameDay = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000523")), LocalDate(2026, 11, 25),
    OperationDetails.Income(card, 85_000_000, salary, null), null, emptySet(), null, null, null, meta,
)

private val usdRateOctober1 = ExchangeRate(
    ExchangeRateId(Uuid.parse("00000000-0000-0000-0000-000000000301")), LocalDate(2026, 10, 1),
    USD, AMD, FixedDecimal.parse("400"), RateSource.CBA, meta,
)
private val usdRateOctober20 = ExchangeRate(
    ExchangeRateId(Uuid.parse("00000000-0000-0000-0000-000000000302")), LocalDate(2026, 10, 20),
    USD, AMD, FixedDecimal.parse("390"), RateSource.CBA, meta,
)

private val baseInput = BudgetInput(
    mainCurrency = AMD,
    startMonth = october,
    accounts = listOf(cardAccount, cashAccount, usdCardAccount, depositAccount, usdCashAccount),
    categories = categoryList,
    operations = emptyList(),
    allocations = emptyList(),
    rates = RateTable(emptyList(), AMD),
    today = today,
)

private fun monthlyRule(index: Int, details: OperationDetails) = RecurringOperation(
    RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-0000000007$index")), details, null,
    RecurrenceRule(LocalDate(2026, 1, 25), null, PeriodUnit.MONTH, 1), null, meta,
)
private val salaryRule = monthlyRule(11, OperationDetails.Income(card, 250_000, salary, null))
private val refundRule = monthlyRule(12, OperationDetails.Income(card, 4_000, food, null))
private val depositToCardRule = monthlyRule(13, OperationDetails.Transfer(deposit, 30_000, card, 30_000, null))
private val usdSalaryRule = monthlyRule(14, OperationDetails.Income(usdCard, 100, salary, null))
private val inNovember25 = PlannedOccurrence(salaryRule, LocalDate(2026, 11, 25))
private val salaryInflow = ExpectedInflow(
    InflowSource.FromRecurring(salaryRule, LocalDate(2026, 11, 25)),
    BreakdownLine.ExpectedRecurringLine(salaryRule.id, LocalDate(2026, 11, 25), Money(250_000, AMD), null, Money(250_000, AMD)),
)

class ExpectedIncomeCalculatorTest {

    @Test
    fun `WHEN income is dated today EXPECT nothing is expected`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(salaryToday))
        val expected = ExpectedIncome.NONE

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income is dated tomorrow EXPECT it is expected with its total`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(salaryTomorrow))
        val expected = ExpectedIncome(
            listOf(
                ExpectedInflow(
                    salaryTomorrow,
                    BreakdownLine.OperationLine(
                        salaryTomorrow.id, salaryTomorrow.date, OperationKind.INCOME, card, salary,
                        Money(10_000, AMD), null, Money(10_000, AMD),
                    ),
                ),
            ),
            Money(10_000, AMD),
        )

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income is dated the last day of the month EXPECT it is expected and the first of next month is not`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(salaryOnLastDay, salaryOnFirstOfDecember))
        val expected = listOf(salaryOnLastDay.id)

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, november).items.mapNotNull { it.operation?.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the shown month is over EXPECT nothing is expected`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(salaryTomorrow))
        val expected = ExpectedIncome.NONE

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, october)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN today is the last day of the shown month EXPECT nothing is expected`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(salaryOnFirstOfDecember), today = LocalDate(2026, 11, 30))
        val expected = ExpectedIncome.NONE

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the shown month is in the future EXPECT the rest of this month and the whole shown month`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(salaryTomorrow, salaryOnDecember25, salaryOnJanuary1))
        val expected = listOf(salaryTomorrow.id, salaryOnDecember25.id)

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, december).items.mapNotNull { it.operation?.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income arrives on tracking account EXPECT it is not expected`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(depositIncome))
        val expected = emptyList<OperationId>()

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, november).items.mapNotNull { it.operation?.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income has no category or a category of both kinds EXPECT it is expected`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(uncategorizedIncome, rentIncome))
        val expected = listOf(rentIncome.id, uncategorizedIncome.id)

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, november).items.mapNotNull { it.operation?.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income has an expense category EXPECT it is not expected as it is a refund`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(foodRefund))
        val expected = emptyList<OperationId>()

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, november).items.mapNotNull { it.operation?.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt is received EXPECT it is expected and a given one is not`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(debtReceived, debtGiven))
        val expected = listOf(debtReceived.id)

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, november).items.mapNotNull { it.operation?.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer goes from tracking to budget account EXPECT it is expected`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(fromDeposit))
        val expected = listOf(fromDeposit.id)

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, november).items.mapNotNull { it.operation?.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer goes between budget accounts EXPECT it is not expected`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(cardToCash))
        val expected = emptyList<OperationId>()

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, november).items.mapNotNull { it.operation?.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer goes from budget to tracking account EXPECT it is not expected`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(cardToDeposit))
        val expected = emptyList<OperationId>()

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, november).items.mapNotNull { it.operation?.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is an expense EXPECT it is not expected`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(foodExpense))
        val expected = emptyList<OperationId>()

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, november).items.mapNotNull { it.operation?.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations come in any order EXPECT they are ordered by date`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(laterIncome, earlierIncome))
        val expected = listOf(earlierIncome.id, laterIncome.id)

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, november).items.mapNotNull { it.operation?.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two incomes fall on one day EXPECT the larger one first`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(cashbackToday, bigSalarySameDay))
        val expected = listOf(bigSalarySameDay.id, cashbackToday.id)

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, november).items.mapNotNull { it.operation?.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a smaller income is earlier than a larger one EXPECT date order kept`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(bigSalarySameDay, earlierIncome))
        val expected = listOf(earlierIncome.id, bigSalarySameDay.id)

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, november).items.mapNotNull { it.operation?.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer comes from a main currency account EXPECT the amount of the source in main currency`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(depositToUsdCard))
        val expected = ExpectedIncome(
            listOf(
                ExpectedInflow(
                    depositToUsdCard,
                    BreakdownLine.OperationLine(
                        depositToUsdCard.id, depositToUsdCard.date, OperationKind.TRANSFER, usdCard, null,
                        Money(1_000, USD), null, Money(390_000, AMD),
                    ),
                ),
            ),
            Money(390_000, AMD),
        )

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer comes from another currency EXPECT the credited amount`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(usdCashToCard))
        val expected = ExpectedIncome(
            listOf(
                ExpectedInflow(
                    usdCashToCard,
                    BreakdownLine.OperationLine(
                        usdCashToCard.id, usdCashToCard.date, OperationKind.TRANSFER, card, null,
                        Money(3_900_000, AMD), null, Money(3_900_000, AMD),
                    ),
                ),
            ),
            Money(3_900_000, AMD),
        )

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income is in another currency EXPECT it is converted by the latest rate on or before its date`() {
        // Prepare
        val input = baseInput.copy(
            operations = listOf(usdIncome),
            rates = RateTable(listOf(usdRateOctober20, usdRateOctober1), AMD),
        )
        val expected = ExpectedIncome(
            listOf(
                ExpectedInflow(
                    usdIncome,
                    BreakdownLine.OperationLine(
                        usdIncome.id, usdIncome.date, OperationKind.INCOME, usdCard, salary,
                        Money(1_000, USD), FixedDecimal.parse("390"), Money(390_000, AMD),
                    ),
                ),
            ),
            Money(390_000, AMD),
        )

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income is in a currency without a rate EXPECT nothing is expected`() {
        // Prepare
        val input = baseInput.copy(operations = listOf(usdIncome))
        val expected = ExpectedIncome.NONE

        // Do
        val actual = ExpectedIncomeCalculator.calculate(input, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the expected day comes EXPECT free money grows by exactly the expected total`() {
        // Prepare
        val operations = listOf(salaryTomorrow, foodRefund, debtReceived, debtGiven, fromDeposit, cardToCash, foodExpense, depositIncome)
        val beforeInput = baseInput.copy(operations = operations)
        val afterInput = beforeInput.copy(today = LocalDate(2026, 11, 30))
        val freeBefore = (BudgetCalculator.calculate(beforeInput, november).month(november) as BudgetMonth.Active).free.total
        val freeAfter = (BudgetCalculator.calculate(afterInput, november).month(november) as BudgetMonth.Active).free.total
        val expected = freeAfter - freeBefore

        // Do
        val actual = ExpectedIncomeCalculator.calculate(beforeInput, november).total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income rule has an occurrence this month EXPECT it is expected with its total`() {
        // Prepare
        val expected = ExpectedIncome(listOf(salaryInflow), Money(250_000, AMD))

        // Do
        val actual = ExpectedIncomeCalculator.calculate(baseInput, november, listOf(inNovember25))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income rule occurrence is overdue or today EXPECT both expected and only the overdue one marked due`() {
        // Prepare
        val overdue = PlannedOccurrence(salaryRule, LocalDate(2026, 11, 18))
        val dueToday = PlannedOccurrence(depositToCardRule, LocalDate(2026, 11, 20))
        val expected = listOf(true, false)

        // Do
        val actual = ExpectedIncomeCalculator.calculate(baseInput, november, listOf(overdue, dueToday)).items.map { it.due }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN today is the last day of the month and an income rule is overdue EXPECT the occurrence is expected`() {
        // Prepare
        val lastDay = baseInput.copy(today = LocalDate(2026, 11, 30), operations = listOf(salaryTomorrow))
        val overdue = PlannedOccurrence(salaryRule, LocalDate(2026, 11, 18))
        val expected = listOf(InflowSource.FromRecurring(salaryRule, LocalDate(2026, 11, 18)))

        // Do
        val actual = ExpectedIncomeCalculator.calculate(lastDay, november, listOf(overdue)).items.map { it.source }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income rule occurrence is in the future EXPECT it is not marked due`() {
        // Prepare
        val expected = listOf(false)

        // Do
        val actual = ExpectedIncomeCalculator.calculate(baseInput, november, listOf(inNovember25)).items.map { it.due }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule is a refund to an expense category EXPECT nothing is expected`() {
        // Prepare
        val expected = ExpectedIncome.NONE

        // Do
        val actual = ExpectedIncomeCalculator.calculate(
            baseInput, november, listOf(PlannedOccurrence(refundRule, LocalDate(2026, 11, 25))),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule is a transfer from a tracking account to a budget one EXPECT it is expected`() {
        // Prepare
        val expected = listOf(Money(30_000, AMD))

        // Do
        val actual = ExpectedIncomeCalculator.calculate(
            baseInput, november, listOf(PlannedOccurrence(depositToCardRule, LocalDate(2026, 11, 25))),
        ).items.map { it.line.amount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule occurrence is in a later month EXPECT it is not expected in this one`() {
        // Prepare
        val expected = ExpectedIncome.NONE

        // Do
        val actual = ExpectedIncomeCalculator.calculate(
            baseInput, november, listOf(PlannedOccurrence(salaryRule, LocalDate(2026, 12, 25))),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule has no rate to the main currency EXPECT it is skipped`() {
        // Prepare
        val expected = ExpectedIncome.NONE

        // Do
        val actual = ExpectedIncomeCalculator.calculate(
            baseInput, november, listOf(PlannedOccurrence(usdSalaryRule, LocalDate(2026, 11, 25))),
        )

        // Check
        assertEquals(expected, actual)
    }
}
