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
private const val SEP = "\u2006\u2060"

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
            partial = true,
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
    fun `WHEN chips built EXPECT sums without currency sign`() {
        // Prepare
        val expected = listOf("Пустые как в ноябре · 200${SEP}000", "Покрыть перерасход · 8${SEP}000")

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
        val short = AllocatePlan(
            mapOf(food to Money(1, AMD), taxi to Money(1, AMD)), emptyMap(), Money(800_000, AMD), Money(300_000, AMD), partial = true,
        )
        val partOnly = AllocatePlan(mapOf(taxi to Money(1, AMD)), emptyMap(), Money(800_000, AMD), Money(300_000, AMD), partial = true)
        val none = AllocatePlan(emptyMap(), emptyMap(), Money(800_000, AMD), Money(0, AMD))
        val expected = listOf(
            "Распределено в 2 конверта",
            "Хватило на 1 конверт · не хватает 5${SEP}000",
            "Хватило только на часть · не хватает 5${SEP}000",
            "Свободных денег нет — покрывать нечем",
        )

        // Do
        val actual = listOf(full, short, partOnly, none).map { AllocateBulk.doneText(it) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last month applied with an archived empty envelope EXPECT nothing put into it`() {
        // Prepare
        val archivedRent = rentLastMonth.copy(archived = true)
        val expected = true

        // Do
        val actual = AllocateBulk.lastMonth(listOf(archivedRent), AMD).isEmpty

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an envelope changed by hand after the action EXPECT undo leaves it`() {
        // Prepare
        val plan = AllocatePlan(
            after = mapOf(rent to Money(20_000_000, AMD), food to Money(8_000_000, AMD)),
            before = mapOf(rent to Money(0, AMD), food to Money(0, AMD)),
            wanted = Money(28_000_000, AMD),
            added = Money(28_000_000, AMD),
        )
        val rentAsSet = emptyRow.copy(allocated = Money(20_000_000, AMD))
        val foodByHand = foodTyped.copy(allocated = Money(6_000_000, AMD))
        val expected = mapOf(rent to Money(0, AMD))

        // Do
        val actual = AllocateBulk.undo(plan, listOf(rentAsSet, foodByHand))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an amount is still on its way to the budget EXPECT covering waits`() {
        // Prepare
        val parentDraft = emptyRow.copy(allocated = Money(5_000_000, AMD), pending = true)
        val expected = false

        // Do
        val actual = AllocateBulk.canCover(listOf(parentDraft, taxiOver))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN typed amount cleared the only minus EXPECT cover chip stays disabled without amount`() {
        // Prepare
        val typed = taxiOver.copy(allocated = Money(500_000, AMD), held = Money(0, AMD))
        val expected = BulkChip("Покрыть перерасход", enabled = false)

        // Do
        val actual = AllocateBulk.coverState(listOf(taxiOver), listOf(typed), AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN typed into the only empty envelope with last month money EXPECT last month chip stays disabled`() {
        // Prepare
        val typed = rentLastMonth.copy(allocated = Money(500, AMD))
        val expected = BulkChip("Пустые как в ноябре", enabled = false)

        // Do
        val actual = AllocateBulk.lastMonthState(listOf(rentLastMonth), listOf(typed), AMD, "ноябре")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one envelope of two typed into EXPECT chip amount by the live rows`() {
        // Prepare
        val typed = rentLastMonth.copy(allocated = Money(500, AMD))
        val cafeLastMonth = taxiNothingBefore.copy(lastMonthAllocated = Money(3_000_000, AMD))
        val expected = BulkChip("Пустые как в ноябре · 30${SEP}000", enabled = true)

        // Do
        val actual = AllocateBulk.lastMonthState(listOf(rentLastMonth, cafeLastMonth), listOf(typed, cafeLastMonth), AMD, "ноябре")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row is being typed into EXPECT chips see it as before the first key`() {
        // Prepare
        val typed = rentLastMonth.copy(allocated = Money(500, AMD), pending = true)
        val expected = listOf(rentLastMonth, foodTyped)

        // Do
        val actual = AllocateBulk.shownRows(listOf(typed, foodTyped), rentLastMonth)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN free money lasts exactly to the end of an envelope EXPECT it counted as covered`() {
        // Prepare
        val expected = "Хватило на 1 конверт · не хватает 5${SEP}000"

        // Do
        val actual = AllocateBulk.doneText(AllocateBulk.coverAll(listOf(foodOver, taxiOver), Money(300_000, AMD)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN parent and subcategory are both in the red EXPECT each covered by its own minus`() {
        // Prepare
        val parent = AllocateRow(rent, "Home", visual, Money(100_000, AMD), Money(-200_000, AMD), null, held = Money(-200_000, AMD), role = EnvelopeRole.Pool)
        val child = AllocateRow(taxi, "Internet", visual, Money(0, AMD), Money(-300_000, AMD), null, held = Money(-300_000, AMD), role = EnvelopeRole.Child)
        val expected = mapOf(rent to Money(300_000, AMD), taxi to Money(300_000, AMD))

        // Do
        val actual = AllocateBulk.coverAll(listOf(parent, child), Money(10_000_000, AMD)).after

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an envelope left the list after the action EXPECT undo puts it back`() {
        // Prepare
        val plan = AllocatePlan(
            after = mapOf(taxi to Money(500_000, AMD)),
            before = mapOf(taxi to Money(0, AMD)),
            wanted = Money(500_000, AMD),
            added = Money(500_000, AMD),
        )
        val expected = mapOf(taxi to Money(0, AMD))

        // Do
        val actual = AllocateBulk.undo(plan, listOf(emptyRow))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN every amount is in the budget EXPECT covering allowed`() {
        // Prepare
        val expected = true

        // Do
        val actual = AllocateBulk.canCover(listOf(foodOver, taxiOver))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing to repeat or cover before typing EXPECT no chip states`() {
        // Prepare
        val expected = listOf<BulkChip?>(null, null)

        // Do
        val actual = listOf(
            AllocateBulk.lastMonthState(listOf(taxiNothingBefore), listOf(taxiNothingBefore), AMD, "ноябре"),
            AllocateBulk.coverState(listOf(emptyRow), listOf(emptyRow), AMD),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelopes are in the red EXPECT active cover chip with the sum`() {
        // Prepare
        val expected = BulkChip("Покрыть перерасход · 8${SEP}000", enabled = true)

        // Do
        val actual = AllocateBulk.coverState(listOf(foodOver, taxiOver), listOf(foodOver, taxiOver), AMD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN what is spent without a category is in the red EXPECT it not covered`() {
        // Prepare
        val loose = foodOver.copy(categoryId = CategoryId.UNCATEGORIZED)
        val expected = setOf(taxi)

        // Do
        val actual = AllocateBulk.coverAll(listOf(loose, taxiOver), Money(10_000_000, AMD)).after.keys

        // Check
        assertEquals(expected, actual)
    }
}
