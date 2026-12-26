package app.moneta.core.analytics

import app.moneta.core.analytics.internal.FlowExtractor
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val day = LocalDate(2026, 11, 12)
private val counterparty = PayeeId(Uuid.fromLongs(0, 41))

private val cardExpense = Operation(
    OperationId(Uuid.fromLongs(0, 501)), day, OperationDetails.Expense(card, 2_000, cafe, null),
    null, emptySet(), null, null, null, meta,
)
private val depositExpense = cardExpense.copy(details = OperationDetails.Expense(deposit, 2_000, cafe, null))
private val salaryIncome = cardExpense.copy(details = OperationDetails.Income(card, 10_000, salary, null))
private val bonusIncome = cardExpense.copy(details = OperationDetails.Income(card, 10_000, bonus, null))
private val uncategorizedIncome = cardExpense.copy(details = OperationDetails.Income(card, 10_000, null, null))
private val foodRefund = cardExpense.copy(details = OperationDetails.Income(card, 500, food, null))
private val debtGiven = cardExpense.copy(details = OperationDetails.Debt(card, 3_000, DebtDirection.GIVEN, counterparty))
private val debtGivenFromFood = cardExpense.copy(details = OperationDetails.Debt(card, 3_000, DebtDirection.GIVEN, counterparty, food))
private val debtReceived = cardExpense.copy(details = OperationDetails.Debt(card, 3_000, DebtDirection.RECEIVED, counterparty))
private val cardToCash = cardExpense.copy(details = OperationDetails.Transfer(card, 4_000, cash, 4_000, null))
private val cardToDeposit = cardExpense.copy(details = OperationDetails.Transfer(card, 4_000, deposit, 4_000, null))
private val depositToCard = cardExpense.copy(details = OperationDetails.Transfer(deposit, 4_000, card, 4_000, null))
private val cardToLoan = cardExpense.copy(details = OperationDetails.Transfer(card, 4_000, loan, 4_000, null))
private val loanToCard = cardExpense.copy(details = OperationDetails.Transfer(loan, 4_000, card, 4_000, null))
private val futureExpense = cardExpense.copy(date = LocalDate(2026, 11, 19))
private val usdExpense = cardExpense.copy(details = OperationDetails.Expense(usdCard, 1_000, taxi, null))
private val usdCardToDeposit = cardExpense.copy(details = OperationDetails.Transfer(usdCard, 1_000, deposit, 390_000, null))
private val usdExpenseBeforeFirstRate = usdExpense.copy(date = LocalDate(2026, 10, 20))

private val monthlyRule = RecurringOperation(
    RecurringOperationId(Uuid.fromLongs(0, 601)), OperationDetails.Expense(card, 2_000, cafe, null), null,
    RecurrenceRule(LocalDate(2026, 10, 12), null, PeriodUnit.MONTH, 1), null, meta,
)
private val oneTimeRule = monthlyRule.copy(id = RecurringOperationId(Uuid.fromLongs(0, 602)), rule = RecurrenceRule(day, null, PeriodUnit.DAY, 1, count = 1))

private fun shapes(operation: Operation) =
    FlowExtractor.extract(baseInput.copy(operations = listOf(operation))).flows.map {
        Triple(it.type, it.categoryId, it.amount.amountMinor)
    }

class FlowExtractorTest {
    @Test
    fun `WHEN budget account expense extracted EXPECT expense flow in its category`() {
        // Prepare
        val expected = listOf(Triple(FlowType.EXPENSE, cafe, 2_000L))

        // Do
        val actual = shapes(cardExpense)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN given debt with category extracted EXPECT expense flow in that category`() {
        // Prepare
        val expected = listOf(Triple(FlowType.EXPENSE, food, 3_000L))

        // Do
        val actual = shapes(debtGivenFromFood)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN off-budget account expense extracted EXPECT no flow`() {
        // Prepare
        val expected = emptyList<Triple<FlowType, CategoryId, Long>>()

        // Do
        val actual = shapes(depositExpense)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income with income and both categories extracted EXPECT income flows`() {
        // Prepare
        val expected = listOf(FlowType.INCOME, FlowType.INCOME, FlowType.INCOME)

        // Do
        val actual = listOf(salaryIncome, bonusIncome, uncategorizedIncome).map { shapes(it).single().first }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income with expense category extracted EXPECT refund in that envelope`() {
        // Prepare
        val expected = listOf(Triple(FlowType.REFUND, food, 500L))

        // Do
        val actual = shapes(foodRefund)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer to a loan without category extracted EXPECT ordinary expense`() {
        // Prepare
        val expected = listOf(Triple(FlowType.EXPENSE, CategoryId.UNCATEGORIZED, 4_000L))

        // Do
        val actual = shapes(cardToLoan)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN debt given and received extracted EXPECT expense and income without category`() {
        // Prepare
        val expected = listOf(
            Triple(FlowType.EXPENSE, CategoryId.UNCATEGORIZED, 3_000L),
            Triple(FlowType.INCOME, CategoryId.UNCATEGORIZED, 3_000L),
        )

        // Do
        val actual = shapes(debtGiven) + shapes(debtReceived)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer between budget accounts extracted EXPECT no flow`() {
        // Prepare
        val expected = emptyList<Triple<FlowType, CategoryId, Long>>()

        // Do
        val actual = shapes(cardToCash)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer to deposit without category extracted EXPECT set aside marked as savings transfer`() {
        // Prepare
        val expected = FlowType.SET_ASIDE to true

        // Do
        val flow = FlowExtractor.extract(baseInput.copy(operations = listOf(cardToDeposit))).flows.single()
        val actual = flow.type to flow.isSavingsTransfer

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer to deposit from an envelope extracted EXPECT expense marked as savings transfer`() {
        // Prepare
        val expected = FlowType.EXPENSE to true
        val fromEnvelope = cardExpense.copy(details = OperationDetails.Transfer(card, 4_000, deposit, 4_000, food))

        // Do
        val flow = FlowExtractor.extract(baseInput.copy(operations = listOf(fromEnvelope))).flows.single()
        val actual = flow.type to flow.isSavingsTransfer

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer to loan extracted EXPECT expense not marked as savings transfer`() {
        // Prepare
        val expected = FlowType.EXPENSE to false

        // Do
        val flow = FlowExtractor.extract(baseInput.copy(operations = listOf(cardToLoan))).flows.single()
        val actual = flow.type to flow.isSavingsTransfer

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer from deposit to budget account extracted EXPECT income marked as savings transfer`() {
        // Prepare
        val expected = FlowType.INCOME to true

        // Do
        val flow = FlowExtractor.extract(baseInput.copy(operations = listOf(depositToCard))).flows.single()
        val actual = flow.type to flow.isSavingsTransfer

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer from loan to budget account extracted EXPECT plain income`() {
        // Prepare
        val expected = FlowType.INCOME to false

        // Do
        val flow = FlowExtractor.extract(baseInput.copy(operations = listOf(loanToCard))).flows.single()
        val actual = flow.type to flow.isSavingsTransfer

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation dated after today extracted EXPECT no flow`() {
        // Prepare
        val expected = emptyList<Triple<FlowType, CategoryId, Long>>()

        // Do
        val actual = shapes(futureExpense)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN dollar expense extracted EXPECT amount at the rate of its date`() {
        // Prepare
        val expected = listOf(Triple(FlowType.EXPENSE, taxi, 410_000L))

        // Do
        val actual = shapes(usdExpense)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer from dollar card to AMD deposit extracted EXPECT amount of the AMD side`() {
        // Prepare
        val expected = 390_000L

        // Do
        val actual = shapes(usdCardToDeposit).single().third

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate is missing EXPECT warning and no flow`() {
        // Prepare
        val expected = listOf<Any>(
            emptyList<AnalyticsFlow>(),
            listOf(AnalyticsWarning.MissingRate(usdExpenseBeforeFirstRate.id, usdExpenseBeforeFirstRate.date, USD)),
        )

        // Do
        val extracted = FlowExtractor.extract(baseInput.copy(operations = listOf(usdExpenseBeforeFirstRate)))
        val actual = listOf(extracted.flows, extracted.warnings)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory expense extracted EXPECT top category is the parent`() {
        // Prepare
        val expected = food

        // Do
        val actual = FlowExtractor.extract(baseInput.copy(operations = listOf(cardExpense))).flows.single().topCategoryId

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations posted from a repeating and a one-time rule extracted EXPECT recurring mark only for the repeating`() {
        // Prepare
        val expected = listOf(RecurringMark.RULE, null)
        val operations = listOf(
            cardExpense.copy(recurringOperationId = monthlyRule.id),
            cardExpense.copy(id = OperationId(Uuid.fromLongs(0, 502)), recurringOperationId = oneTimeRule.id),
        )

        // Do
        val actual = FlowExtractor.extract(baseInput.copy(operations = operations, recurringOperations = listOf(monthlyRule, oneTimeRule)))
            .flows.map { it.recurring }

        // Check
        assertEquals(expected, actual)
    }
}
