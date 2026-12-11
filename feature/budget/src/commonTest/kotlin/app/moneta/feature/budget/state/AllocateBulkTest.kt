package app.moneta.feature.budget.state

import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private const val SEP = " ⁠"

private val rent = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000041"))
private val food = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000042"))
private val taxi = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000043"))
private val visual = CategoryVisual("category", CategoryColor.Green)

private val emptyRow = AllocateRow(rent, "Rent", visual, Money(0, AMD), Money(0, AMD), null)
private val rentLastMonth = emptyRow.copy(lastMonthAllocated = Money(20_000_000, AMD))
private val foodTyped = AllocateRow(food, "Food", visual, Money(5_000_000, AMD), Money(5_000_000, AMD), null, lastMonthAllocated = Money(8_000_000, AMD))
private val taxiNothingBefore = AllocateRow(taxi, "Taxi", visual, Money(0, AMD), Money(0, AMD), null)

private val foodOver = AllocateRow(food, "Food", visual, Money(1_000_000, AMD), Money(-300_000, AMD), null, held = Money(-300_000, AMD))
private val taxiOver = AllocateRow(taxi, "Taxi", visual, Money(0, AMD), Money(-500_000, AMD), null, held = Money(-500_000, AMD))

class AllocateBulkTest {

    @Test
    fun `WHEN last month applied EXPECT only empty envelopes get last month allocation`() {
        // Prepare
        val expected = AllocatePlan(
            after = mapOf(rent to Money(20_000_000, AMD)),
            before = mapOf(rent to Money(0, AMD)),
            wanted = Money(20_000_000, AMD),
            added = Money(20_000_000, AMD),
        )

        // Do
        val actual = AllocateBulk.lastMonth(listOf(rentLastMonth, foodTyped, taxiNothingBefore), AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN free money covers all overspending EXPECT every envelope topped up to zero`() {
        // Prepare
        val expected = AllocatePlan(
            after = mapOf(food to Money(1_300_000, AMD), taxi to Money(500_000, AMD)),
            before = mapOf(food to Money(1_000_000, AMD), taxi to Money(0, AMD)),
            wanted = Money(800_000, AMD),
            added = Money(800_000, AMD),
        )

        // Do
        val actual = AllocateBulk.coverAll(listOf(emptyRow, foodOver, taxiOver), Money(10_000_000, AMD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN free money runs out EXPECT envelopes covered in list order and the last one partly`() {
        // Prepare
        val expected = AllocatePlan(
            after = mapOf(food to Money(1_300_000, AMD), taxi to Money(100_000, AMD)),
            before = mapOf(food to Money(1_000_000, AMD), taxi to Money(0, AMD)),
            wanted = Money(800_000, AMD),
            added = Money(400_000, AMD),
        )

        // Do
        val actual = AllocateBulk.coverAll(listOf(foodOver, taxiOver), Money(400_000, AMD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no free money EXPECT nothing covered`() {
        // Prepare
        val expected = AllocatePlan(emptyMap(), emptyMap(), Money(800_000, AMD), Money(0, AMD))

        // Do
        val actual = AllocateBulk.coverAll(listOf(foodOver, taxiOver), Money(-100_000, AMD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN typed amount already clears a minus EXPECT that envelope not covered`() {
        // Prepare
        val cleared = foodOver.copy(allocated = Money(1_500_000, AMD), held = Money(200_000, AMD), pending = true)
        val expected = mapOf(taxi to Money(500_000, AMD))

        // Do
        val actual = AllocateBulk.coverAll(listOf(cleared, taxiOver), Money(10_000_000, AMD)).after

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN chips built EXPECT counts and sums without currency sign`() {
        // Prepare
        val expected = listOf("Как в ноябре · 200${SEP}000", "Покрыть перерасходы · 2 · 8${SEP}000")

        // Do
        val actual = listOf(
            AllocateBulk.lastMonthChip(AllocateBulk.lastMonth(listOf(rentLastMonth), AMD), "ноябре"),
            AllocateBulk.coverChip(listOf(foodOver, taxiOver), AMD),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing to repeat or cover EXPECT no chips`() {
        // Prepare
        val expected = listOf<String?>(null, null)

        // Do
        val actual = listOf(
            AllocateBulk.lastMonthChip(AllocateBulk.lastMonth(listOf(taxiNothingBefore), AMD), "ноябре"),
            AllocateBulk.coverChip(listOf(emptyRow), AMD),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN action done EXPECT snackbar text by outcome`() {
        // Prepare
        val full = AllocatePlan(mapOf(rent to Money(1, AMD), food to Money(1, AMD)), emptyMap(), Money(800_000, AMD), Money(800_000, AMD))
        val short = AllocatePlan(mapOf(food to Money(1, AMD)), emptyMap(), Money(800_000, AMD), Money(300_000, AMD))
        val none = AllocatePlan(emptyMap(), emptyMap(), Money(800_000, AMD), Money(0, AMD))
        val expected = listOf(
            "Распределено в 2 конверта",
            "Хватило на 1 конверт · не хватает 5${SEP}000",
            "Свободных денег нет — покрывать нечем",
        )

        // Do
        val actual = listOf(full, short, none).map { AllocateBulk.doneText(it) }

        // Check
        assertEquals(expected, actual)
    }
}
