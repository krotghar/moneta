package app.moneta.feature.budget.state

import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val november = YearMonth(2026, 11)
private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000071"))
private val visual = CategoryVisual("category", CategoryColor.Green)

private val overspentRow = AllocateRow(
    food, "Food", visual, Money(1_000, AMD), Money(-300, AMD), Money(700, AMD), lastMonthAllocated = Money(900, AMD),
)
private val overspentFigures = EnvelopeEditFigures(
    was = Money(1_000, AMD), available = Money(-300, AMD), carryover = Money(0, AMD), spent = Money(1_300, AMD),
    refunds = Money(0, AMD), free = Money(5_000, AMD),
)
private val leftRow = AllocateRow(
    food, "Food", visual, Money(1_000, AMD), Money(600, AMD), Money(1_000, AMD), lastMonthAllocated = Money(1_000, AMD),
)
private val leftFigures = overspentFigures.copy(available = Money(600, AMD))

class QuickAmountsTest {

    @Test
    fun `WHEN envelope overspent EXPECT cover, last month, spent last month and usual`() {
        // Prepare
        val expected = listOf(
            QuickAmount(QuickKind.Cover, "Покрыть из Свободных", Money(300, AMD), AllocationInput.Add(300)),
            QuickAmount(QuickKind.LastAllocated, "Как в ноябре", Money(900, AMD), AllocationInput.Set(900)),
            QuickAmount(QuickKind.LastSpent, "Потрачено в ноябре", Money(700, AMD), AllocationInput.Set(700)),
            QuickAmount(QuickKind.Usual, "Сколько обычно тратим", Money(800, AMD), AllocationInput.Set(800)),
        )

        // Do
        val actual = quickAmounts(overspentRow, overspentFigures, Money(800, AMD), november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money left and other actions would change nothing EXPECT only returning the rest`() {
        // Prepare
        val expected = listOf(
            QuickAmount(QuickKind.ReturnRest, "Вернуть остаток в Свободные", Money(600, AMD), AllocationInput.Add(-600)),
        )

        // Do
        val actual = quickAmounts(leftRow, leftFigures, Money(1_000, AMD), november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN free money below zero EXPECT closing its minus instead of returning the rest`() {
        // Prepare
        val expected = listOf(
            QuickAmount(QuickKind.CloseFreeMinus, "Закрыть минус Свободных", Money(200, AMD), AllocationInput.Add(-200)),
        )

        // Do
        val actual = quickAmounts(leftRow, leftFigures.copy(free = Money(-200, AMD)), null, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN group money could not cover subcategories EXPECT covering them with its own minus`() {
        // Prepare
        val row = overspentRow.copy(
            role = EnvelopeRole.Pool, childrenUncovered = Money(500, AMD), lastMonthAllocated = null, lastMonthSpent = null,
        )
        val expected = listOf(
            QuickAmount(QuickKind.Cover, "Покрыть подкатегории из Свободных", Money(800, AMD), AllocationInput.Add(800)),
        )

        // Do
        val actual = quickAmounts(row, overspentFigures, null, november)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last month was spent otherwise than allocated EXPECT both amounts to repeat`() {
        // Prepare
        val expected = LastMonth(allocated = Money(900, AMD), spent = Money(700, AMD))

        // Do
        val actual = overspentRow.lastMonth

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all that was allocated last month is spent EXPECT one amount to repeat`() {
        // Prepare
        val figures = leftFigures.copy(lastMonth = leftRow.lastMonth)
        val expected = listOf(EditChip(EditChipKind.LastMonth, "как в ноябре · 10", Money(1_000, AMD)))

        // Do
        val actual = EnvelopeEditor.chips(figures, november, currentMinor = null)
            .filter { it.kind == EditChipKind.LastMonth || it.kind == EditChipKind.LastSpent }

        // Check
        assertEquals(expected, actual)
    }
}
