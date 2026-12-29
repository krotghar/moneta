package app.moneta.feature.budget.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaverScope
import app.moneta.core.budget.BreakdownLine
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationKind
import app.moneta.feature.budget.state.BudgetNames
import app.moneta.feature.budget.state.EnvelopeMove
import app.moneta.feature.budget.state.MoveEnd
import app.moneta.feature.budget.state.MoveSide
import app.moneta.feature.budget.state.OperationNote
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val card = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val usdCard = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
private val savings = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000013"))
private val cafe = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000031"))
private val salary = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000032"))
private val expenseId = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000101"))
private val commentOnlyId = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000102"))
private val incomeId = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000103"))
private val transferId = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000104"))
private val debtId = OperationId(Uuid.parse("00000000-0000-0000-0000-000000000105"))
private val date = LocalDate(2026, 11, 29)

private val names = BudgetNames(
    categories = mapOf(cafe to "Кафе", salary to "Зарплата"),
    accounts = mapOf(card to "Карта", usdCard to "Карта USD", savings to "Накопительный"),
    operations = mapOf(
        expenseId to OperationNote("Пиццерия", "обед", null, null),
        commentOnlyId to OperationNote(null, "обед", null, null),
        incomeId to OperationNote("Работодатель", null, null, null),
        transferId to OperationNote(null, null, savings, card),
        debtId to OperationNote("Аня", null, null, null),
    ),
)

private val expense = BreakdownLine.OperationLine(
    expenseId, date, OperationKind.EXPENSE, card, cafe, Money(630_000, AMD), null, Money(-630_000, AMD),
)
private val commentOnlyExpense = expense.copy(operationId = commentOnlyId)
private val income = BreakdownLine.OperationLine(
    incomeId, date, OperationKind.INCOME, card, salary, Money(85_000_000, AMD), null, Money(85_000_000, AMD),
)
private val refund = income.copy(categoryId = cafe)
private val transferOut = BreakdownLine.OperationLine(
    transferId, date, OperationKind.TRANSFER, card, null, Money(5_000_000, AMD), null, Money(-5_000_000, AMD),
)
private val transferIn = BreakdownLine.OperationLine(
    transferId, date, OperationKind.TRANSFER, card, null, Money(5_000_000, AMD), null, Money(5_000_000, AMD),
)
private val debtGiven = BreakdownLine.OperationLine(
    debtId, date, OperationKind.DEBT, card, null, Money(100_000, AMD), null, Money(-100_000, AMD),
)
private val usdExpense = BreakdownLine.OperationLine(
    expenseId, LocalDate(2026, 11, 15), OperationKind.EXPENSE, usdCard, cafe,
    Money(2_480, USD), FixedDecimal.parse("390"), Money(-967_200, AMD),
)

class BreakdownTextTest {

    @Test
    fun `WHEN expense titled EXPECT payee first`() {
        // Prepare
        val expected = "Пиццерия"

        // Do
        val actual = operationTitle(expense, names, incoming = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense has no payee EXPECT its comment`() {
        // Prepare
        val expected = "обед"

        // Do
        val actual = operationTitle(commentOnlyExpense, names, incoming = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income titled EXPECT category first`() {
        // Prepare
        val expected = "Зарплата"

        // Do
        val actual = operationTitle(income, names, incoming = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN refund titled EXPECT payee instead of the envelope category`() {
        // Prepare
        val expected = "Работодатель"

        // Do
        val actual = operationTitle(refund, names, incoming = true, refund = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN incoming transfer titled EXPECT the account it came from`() {
        // Prepare
        val expected = "Перевод с «Накопительный»"

        // Do
        val actual = operationTitle(transferIn, names, incoming = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN given debt titled EXPECT counterparty`() {
        // Prepare
        val expected = "Дал в долг: Аня"

        // Do
        val actual = operationTitle(debtGiven, names, incoming = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation in other currency captioned EXPECT date, account and its own amount`() {
        // Prepare
        val expected = "15 ноя · Карта USD · 24,80 $"

        // Do
        val actual = operationCaption(usdExpense, names)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN open amount edit saved and restored EXPECT the same envelope, month, text and freshness`() {
        // Prepare
        val expected = EnvelopeEdit(CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000041")), YearMonth(2026, 11), "36300+0-500", fresh = false)
        val scope = SaverScope { true }

        // Do
        val saved = with(EnvelopeEditStateSaver) { scope.save(mutableStateOf<EnvelopeEdit?>(expected)) }
        val actual = EnvelopeEditStateSaver.restore(saved!!)?.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN open move saved and restored EXPECT the same month, ends, side, text and freshness`() {
        // Prepare
        val expected = EnvelopeMove(
            YearMonth(2026, 12),
            from = MoveEnd.Free,
            to = MoveEnd.Envelope(CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000045"))),
            text = "5000+0-200",
            fresh = false,
            picking = MoveSide.From,
            attempted = true,
        )
        val scope = SaverScope { true }

        // Do
        val saved = with(EnvelopeMoveStateSaver) { scope.save(mutableStateOf<EnvelopeMove?>(expected)) }
        val actual = EnvelopeMoveStateSaver.restore(saved!!)?.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN move without ends saved and restored EXPECT ends stay unchosen`() {
        // Prepare
        val expected = EnvelopeMove(YearMonth(2026, 12), from = null, to = null, text = "")
        val scope = SaverScope { true }

        // Do
        val saved = with(EnvelopeMoveStateSaver) { scope.save(mutableStateOf<EnvelopeMove?>(expected)) }
        val actual = EnvelopeMoveStateSaver.restore(saved!!)?.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN free money has transfers from savings and without envelope EXPECT both apart from incomes`() {
        // Prepare
        val fromDeposit = transferIn.copy(fromSavings = true)
        val expected = FreeOperations(listOf(income), listOf(fromDeposit), listOf(transferOut))

        // Do
        val actual = splitFreeOperations(listOf(income, fromDeposit, transferOut))

        // Check
        assertEquals(expected, actual)
    }
}
