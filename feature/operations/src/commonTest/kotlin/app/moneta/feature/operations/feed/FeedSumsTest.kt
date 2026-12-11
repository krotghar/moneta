package app.moneta.feature.operations.feed

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.rates.Conversion
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val accountsById = listOf(card, usdCard, oldAccount.copy(inBudget = false, archived = false)).associateBy { it.id }
private val noRates: FeedRates? = null
private val usdToDrams: FeedRates = { _, target, _ -> Conversion.Converted(Money(386_049, target), emptyList()) }

private val expense = Operation(
    id = firstOperationId,
    date = today,
    details = OperationDetails.Expense(cardId, 450_000, cafeId, pizzeriaId),
    comment = null,
    tagIds = emptySet(),
    recurringOperationId = null,
    originalPayee = null,
    externalRef = null,
    meta = meta,
)
private val givenDebt = expense.copy(id = secondOperationId, details = OperationDetails.Debt(cardId, 100_000, DebtDirection.GIVEN, pizzeriaId))
private val receivedDebt = expense.copy(id = secondOperationId, details = OperationDetails.Debt(cardId, 70_000, DebtDirection.RECEIVED, pizzeriaId))
private val income = expense.copy(id = thirdOperationId, details = OperationDetails.Income(cardId, 900_000, salaryId, null))
private val transfer = expense.copy(id = thirdOperationId, details = OperationDetails.Transfer(cardId, 300_000, oldAccountId, 300_000, null))
private val usdExpense = expense.copy(id = secondOperationId, details = OperationDetails.Expense(usdCardId, 1_000, taxiId, null))

private val november = YearMonth(2026, 11)
private val october = YearMonth(2026, 10)
private val earlierCafe = expense.copy(id = secondOperationId, date = LocalDate(2026, 11, 20))
private val octoberCafe = expense.copy(id = thirdOperationId, date = LocalDate(2026, 10, 15))
private val trackingCafe = expense.copy(
    id = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000004")),
    date = LocalDate(2026, 11, 29),
    details = OperationDetails.Expense(oldAccountId, 5_000, cafeId, null),
)
private val futureCafe = expense.copy(
    id = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000005")),
    date = LocalDate(2026, 12, 2),
)
private val uncategorized = expense.copy(details = OperationDetails.Expense(cardId, 1_000, null, null))
private val cafeBelow = Money(-320_000, AMD)
private val octoberBelow = Money(-1_000, AMD)

class FeedSumsTest {

    @Test
    fun `WHEN day has expense debt income and transfer EXPECT total of expense and given debt only`() {
        // Prepare
        val expected = formatAmount(Money(550_000, AMD), AmountSign.Minus)

        // Do
        val actual = FeedSums(AMD, noRates).dayTotal(listOf(expense, givenDebt, income, transfer), accountsById)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN day has no spending EXPECT no total`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = FeedSums(AMD, noRates).dayTotal(listOf(income, transfer), accountsById)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN day has a foreign expense EXPECT converted total rounded with approximately`() {
        // Prepare
        val expected = "≈ " + formatAmount(Money(836_049, AMD), AmountSign.Minus, wholeUnits = true)

        // Do
        val actual = FeedSums(AMD, usdToDrams).dayTotal(listOf(expense, usdExpense), accountsById)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no foreign expense has a rate EXPECT no total`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = FeedSums(AMD, noRates).dayTotal(listOf(usdExpense), accountsById)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN filtered operations have spending and income EXPECT both sums with transfers left out`() {
        // Prepare
        val expected = formatAmount(Money(450_000, AMD), AmountSign.Minus) + " · " + formatAmount(Money(970_000, AMD), AmountSign.Plus)

        // Do
        val actual = FeedSums(AMD, noRates).filterTotal(listOf(expense, income, receivedDebt, transfer), accountsById)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope is below zero in a month EXPECT only its latest budget expense of that month carries it`() {
        // Prepare
        val overspent = mapOf(november to mapOf(cafeId to cafeBelow), october to mapOf(cafeId to octoberBelow))
        val expected = mapOf(firstOperationId to cafeBelow, thirdOperationId to octoberBelow)

        // Do
        val actual = EnvelopeAlerts.of(listOf(expense, uncategorized, trackingCafe, earlierCafe, octoberCafe), accountsById, overspent, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope has a planned expense after today EXPECT the latest past expense carries it`() {
        // Prepare
        val overspent = mapOf(november to mapOf(cafeId to cafeBelow), YearMonth(2026, 12) to mapOf(cafeId to cafeBelow))
        val expected = mapOf(firstOperationId to cafeBelow)

        // Do
        val actual = EnvelopeAlerts.of(listOf(futureCafe, expense, earlierCafe), accountsById, overspent, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no envelope is below zero EXPECT no alerts`() {
        // Prepare
        val expected = emptyMap<OperationId, Money>()

        // Do
        val actual = EnvelopeAlerts.of(listOf(expense, earlierCafe), accountsById, emptyMap(), today)

        // Check
        assertEquals(expected, actual)
    }
}
