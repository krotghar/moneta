package app.moneta.feature.operations.entry.logic

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.DraftBudget
import app.moneta.core.budget.Envelope
import app.moneta.core.budget.Figure
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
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
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)
private val today = LocalDate(2026, 12, 11)
private val december = YearMonth(2026, 12)
private val november = YearMonth(2026, 11)
private val cardId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val depositId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))
private val card = Account(cardId, "Card", AccountType.CARD, AMD, true, false, Money(0, AMD), today, null, null, meta)
private val cash = card.copy(id = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000013")), name = "Cash")
private val deposit = Account(depositId, "Deposit", AccountType.DEPOSIT, AMD, false, false, Money(0, AMD), today, null, null, meta)
private val foodId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000021"))
private val salaryId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000022"))
private val food = Category(foodId, null, "Продукты", CategoryKind.EXPENSE, false, false, null, null, null, meta)
private val salary = Category(salaryId, null, "Зарплата", CategoryKind.INCOME, false, false, null, null, null, meta)
private val categories = listOf(food, salary)

private fun figure(amount: Long, month: YearMonth = december) =
    Figure.of(AMD, listOf(BreakdownLine.AllocationLine(foodId, month, Money(amount, AMD))))

private val emptyFigure = Figure.of(AMD, emptyList())
private val foodEnvelope = Envelope(foodId, emptyFigure, figure(880_000), emptyFigure, figure(880_000), emptyFigure)
private val overspentFood = foodEnvelope.copy(available = figure(-120_000))
private val coveredFood = foodEnvelope.copy(available = figure(0), covered = figure(150_000))
private val decemberMonth = BudgetMonth.Active(december, AMD, december, figure(3_650_000), listOf(foodEnvelope), emptyList())
private val budget = DraftBudget(decemberMonth, decemberMonth, draftWithoutRate = false)
private val foodSpec = EnvelopeSpec(BudgetTarget.Envelope(foodId), "конверт «Продукты»", december, EnvelopeSlot.From)
private val freeSpec = EnvelopeSpec(BudgetTarget.Free, "свободно", december, EnvelopeSlot.From)

class EnvelopeLineTest {

    @Test
    fun `WHEN budget expense with category EXPECT its envelope`() {
        // Prepare
        val expected = BudgetTarget.Envelope(foodId)

        // Do
        val actual = EnvelopeLine.targetOf(EntryKind.Expense, card, null, foodId, categories)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget expense without category EXPECT free money`() {
        // Prepare
        val expected = BudgetTarget.Free

        // Do
        val actual = EnvelopeLine.targetOf(EntryKind.Expense, card, null, null, categories)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense from off-budget account EXPECT no target`() {
        // Do
        val actual = EnvelopeLine.targetOf(EntryKind.Expense, deposit, null, foodId, categories)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN income with income category EXPECT free money`() {
        // Prepare
        val expected = BudgetTarget.Free

        // Do
        val actual = EnvelopeLine.targetOf(EntryKind.Income, card, null, salaryId, categories)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income with expense category EXPECT refund to its envelope`() {
        // Prepare
        val expected = BudgetTarget.Envelope(foodId)

        // Do
        val actual = EnvelopeLine.targetOf(EntryKind.Income, card, null, foodId, categories)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer from budget to off-budget account with category EXPECT its envelope`() {
        // Prepare
        val expected = BudgetTarget.Envelope(foodId)

        // Do
        val actual = EnvelopeLine.targetOf(EntryKind.Transfer, card, deposit, foodId, categories)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer from off-budget to budget account EXPECT free money`() {
        // Prepare
        val expected = BudgetTarget.Free

        // Do
        val actual = EnvelopeLine.targetOf(EntryKind.Transfer, deposit, card, null, categories)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfer between budget accounts EXPECT no target`() {
        // Do
        val actual = EnvelopeLine.targetOf(EntryKind.Transfer, card, cash, null, categories)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN draft in past month EXPECT the month in the label`() {
        // Prepare
        val expected = EnvelopeSpec(BudgetTarget.Envelope(foodId), "конверт «Продукты» в ноябре", november, EnvelopeSlot.From)

        // Do
        val actual = EnvelopeLine.spec(BudgetTarget.Envelope(foodId), LocalDate(2026, 11, 28), categories, today, EnvelopeSlot.From)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no budget target EXPECT no row`() {
        // Do
        val actual = EnvelopeLine.spec(null, today, categories, today, EnvelopeSlot.From)

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN envelope counted EXPECT its name and available`() {
        // Prepare
        val expected = EnvelopeLineUi("конверт «Продукты»", formatAmount(Money(880_000, AMD), AmountSign.Auto), negative = false)

        // Do
        val actual = EnvelopeLine.fill(foodSpec, BudgetState.Counted(budget))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope below zero EXPECT overspending in error`() {
        // Prepare
        val month = decemberMonth.copy(envelopes = listOf(overspentFood))
        val expected = EnvelopeLineUi("конверт «Продукты» · перерасход", formatAmount(Money(-120_000, AMD), AmountSign.Auto), negative = true)

        // Do
        val actual = EnvelopeLine.fill(foodSpec, BudgetState.Counted(budget.copy(after = month)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the group chosen has no money of its own EXPECT what is left in all of it`() {
        // Prepare
        val cafe = food.copy(id = CategoryId(Uuid.fromLongs(2, 1)), parentId = foodId, name = "Кафе")
        val month = decemberMonth.copy(envelopes = listOf(foodEnvelope.copy(available = figure(0)), foodEnvelope.copy(categoryId = cafe.id, available = figure(500_000))))
        val expected = EnvelopeLineUi("конверт «Продукты»", formatAmount(Money(500_000, AMD), AmountSign.Auto), negative = false)

        // Do
        val spec = EnvelopeLine.spec(BudgetTarget.Envelope(foodId), today, categories + cafe, today, EnvelopeSlot.From)
        val actual = EnvelopeLine.fill(spec, BudgetState.Counted(budget.copy(after = month)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the group chosen is below zero as a whole EXPECT overspending in error`() {
        // Prepare
        val cafe = food.copy(id = CategoryId(Uuid.fromLongs(2, 1)), parentId = foodId, name = "Кафе")
        val month = decemberMonth.copy(envelopes = listOf(foodEnvelope.copy(available = figure(0)), foodEnvelope.copy(categoryId = cafe.id, available = figure(-70_000))))
        val expected = EnvelopeLineUi("конверт «Продукты» · перерасход", formatAmount(Money(-70_000, AMD), AmountSign.Auto), negative = true)

        // Do
        val actual = EnvelopeLine.fill(foodSpec.copy(subcategories = listOf(cafe)), BudgetState.Counted(budget.copy(after = month)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN parent covers the envelope EXPECT coverage by the parent in the label`() {
        // Prepare
        val month = decemberMonth.copy(envelopes = listOf(coveredFood))
        val expected = EnvelopeLineUi("конверт «Продукты» · докроет родитель", formatAmount(Money(0, AMD), AmountSign.Auto), negative = false)

        // Do
        val actual = EnvelopeLine.fill(foodSpec, BudgetState.Counted(budget.copy(after = month)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN free money counted EXPECT free money after saving`() {
        // Prepare
        val expected = EnvelopeLineUi("свободно", formatAmount(Money(3_650_000, AMD), AmountSign.Auto), negative = false)

        // Do
        val actual = EnvelopeLine.fill(freeSpec, BudgetState.Counted(budget))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN draft has no rate EXPECT no rate in the label`() {
        // Prepare
        val expected = EnvelopeLineUi("свободно · нет курса", formatAmount(Money(3_650_000, AMD), AmountSign.Auto), negative = false)

        // Do
        val actual = EnvelopeLine.fill(freeSpec, BudgetState.Counted(budget.copy(draftWithoutRate = true)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget is being counted EXPECT the label without an amount`() {
        // Prepare
        val expected = EnvelopeLineUi("конверт «Продукты»", "", negative = false)

        // Do
        val actual = EnvelopeLine.fill(foodSpec, BudgetState.Pending)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget is still of another month EXPECT the label without an amount`() {
        // Prepare
        val expected = EnvelopeLineUi("конверт «Продукты» в ноябре", "", negative = false)
        val novemberSpec = foodSpec.copy(label = "конверт «Продукты» в ноябре", month = november)

        // Do
        val actual = EnvelopeLine.fill(novemberSpec, BudgetState.Counted(budget))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no budget EXPECT no row`() {
        // Do
        val actual = EnvelopeLine.fill(foodSpec, BudgetState.Counted(null))

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN month is before the budget start EXPECT no row`() {
        // Prepare
        val beforeStart = BudgetMonth.BeforeStart(december, AMD, YearMonth(2027, 1), emptyList(), emptyList())

        // Do
        val actual = EnvelopeLine.fill(freeSpec, BudgetState.Counted(DraftBudget(beforeStart, beforeStart, false)))

        // Check
        assertNull(actual)
    }
}
