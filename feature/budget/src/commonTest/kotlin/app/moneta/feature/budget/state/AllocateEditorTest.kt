package app.moneta.feature.budget.state

import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.designsystem.component.KeypadKey
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private const val SEP = "\u2006\u2060"
private val october = YearMonth(2026, 10)

private val first = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000031"))
private val second = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000032"))
private val third = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000033"))

private val greenVisual = CategoryVisual("category", CategoryColor.Green)
private val firstRow = AllocateRow(first, "First", greenVisual, Money(0, AMD), Money(0, AMD), null)
private val secondRow = AllocateRow(second, "Second", greenVisual, Money(0, AMD), Money(0, AMD), null)
private val thirdRow = AllocateRow(third, "Third", greenVisual, Money(0, AMD), Money(0, AMD), null)
private val rows = listOf(firstRow, secondRow, thirdRow)

private val bigSpentRow = firstRow.copy(lastMonthSpent = Money(3_750_000, AMD))
private val overspentRow = firstRow.copy(available = Money(-630_000, AMD))
private val allocatedBeforeRow = firstRow.copy(lastMonthAllocated = Money(5_000_000, AMD), lastMonthSpent = Money(3_750_000, AMD))
private val heldRow = firstRow.copy(available = Money(13_000_000, AMD), held = Money(13_000_000, AMD))
private val heldOverRow = firstRow.copy(available = Money(-410_000, AMD), held = Money(-410_000, AMD))

class AllocateEditorTest {

    @Test
    fun `WHEN an amount has tens of minor units only EXPECT both minor digits`() {
        // Prepare
        val expected = listOf("\u22121${SEP}860${SEP}774,40", "0,05", "15")

        // Do
        val actual = listOf(-186_077_440L, 5L, 1_500L).map { AllocateEditor.plain(Money(it, AMD)) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN positive amount seeded EXPECT its expression`() {
        // Prepare
        val expected = "5000"

        // Do
        val actual = AllocateEditor.seed(Money(500_000, AMD), 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN zero amount seeded EXPECT empty expression`() {
        // Prepare
        val expected = ""

        // Do
        val actual = AllocateEditor.seed(Money(0, AMD), 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN negative amount seeded EXPECT zero minus its absolute value`() {
        // Prepare
        val expected = "0-5000"

        // Do
        val actual = AllocateEditor.seed(Money(-500_000, AMD), 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text is empty EXPECT zero to save`() {
        // Prepare
        val expected = 0L

        // Do
        val actual = AllocateEditor.valueToSave("", 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expression ends with an operator EXPECT value without it`() {
        // Prepare
        val expected = 1_200_000L

        // Do
        val actual = AllocateEditor.valueToSave("12000+", 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expression gives a negative result EXPECT it to save`() {
        // Prepare
        val expected = -20_000L

        // Do
        val actual = AllocateEditor.valueToSave("500-700", 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last month text asked EXPECT allocated amount expression`() {
        // Prepare
        val expected = "50000"

        // Do
        val actual = AllocateEditor.lastMonthText(allocatedBeforeRow)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last spent text asked EXPECT spent amount expression`() {
        // Prepare
        val expected = "37500"

        // Do
        val actual = AllocateEditor.lastSpentText(bigSpentRow)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN overspending covered EXPECT it added to the current value`() {
        // Prepare
        val expected = "11300"

        // Do
        val actual = AllocateEditor.coverText("5000", Money(630_000, AMD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN overspending covered with a dangling operator EXPECT it added to the value before the operator`() {
        // Prepare
        val expected = "18300"

        // Do
        val actual = AllocateEditor.coverText("12000+", Money(630_000, AMD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget holds another amount than typed EXPECT it reseeded`() {
        // Prepare
        val expected: String? = "7000"

        // Do
        val actual = AllocateEditor.reseed("5000", firstRow.copy(allocated = Money(700_000, AMD)), 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget holds the typed amount EXPECT text kept`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = AllocateEditor.reseed("5000+", firstRow.copy(allocated = Money(500_000, AMD)), 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN late snapshot shows a value typed earlier EXPECT text kept`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = AllocateEditor.reseed("1", firstRow.copy(allocated = Money(1_200, AMD), typed = true), 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget shows a value nobody typed here EXPECT it reseeded`() {
        // Prepare
        val expected: String? = "7"

        // Do
        val actual = AllocateEditor.reseed("1", firstRow.copy(allocated = Money(700, AMD), typed = false), 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN typed amount is still pending EXPECT text kept`() {
        // Prepare
        val expected: String? = null

        // Do
        val actual = AllocateEditor.reseed("5000", firstRow.copy(allocated = Money(400_000, AMD), pending = true), 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN done pressed from the middle EXPECT move to the following row`() {
        // Prepare
        val expected: AllocateDone = AllocateDone.Next(third)

        // Do
        val actual = AllocateEditor.done(rows, second)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN done pressed on the last row EXPECT keypad hidden`() {
        // Prepare
        val expected: AllocateDone = AllocateDone.HideKeypad

        // Do
        val actual = AllocateEditor.done(rows, third)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN done pressed with a single row EXPECT keypad hidden`() {
        // Prepare
        val expected: AllocateDone = AllocateDone.HideKeypad

        // Do
        val actual = AllocateEditor.done(listOf(firstRow), first)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN done pressed with focus outside the list EXPECT keypad hidden`() {
        // Prepare
        val expected: AllocateDone = AllocateDone.HideKeypad

        // Do
        val actual = AllocateEditor.done(rows, CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000099")))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last row is focused EXPECT it is last`() {
        // Prepare
        val expected = true

        // Do
        val actual = AllocateEditor.isLast(rows, third)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row before the last is focused EXPECT it is not last`() {
        // Prepare
        val expected = false

        // Do
        val actual = AllocateEditor.isLast(rows, second)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no focus EXPECT the first row`() {
        // Prepare
        val expected = first

        // Do
        val actual = AllocateEditor.resolveFocus(rows, null, 0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN focused row disappeared EXPECT the row at the same index`() {
        // Prepare
        val expected = third

        // Do
        val actual = AllocateEditor.resolveFocus(listOf(firstRow, thirdRow), second, 1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN focused last row disappeared EXPECT the new last row`() {
        // Prepare
        val expected = second

        // Do
        val actual = AllocateEditor.resolveFocus(listOf(firstRow, secondRow), third, 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN caption built for an envelope with money EXPECT what it holds`() {
        // Prepare
        val expected = "в конверте 130${SEP}000\u00A0֏"

        // Do
        val actual = AllocateEditor.caption(heldRow)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN caption built for an envelope in the red EXPECT overspending`() {
        // Prepare
        val expected = "перерасход 4${SEP}100\u00A0֏"

        // Do
        val actual = AllocateEditor.caption(heldOverRow)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN typed amount clears the minus EXPECT caption with what it holds then`() {
        // Prepare
        val row = heldOverRow.copy(allocated = Money(500_000, AMD), held = Money(90_000, AMD), pending = true)
        val expected = "в конверте 900\u00A0֏"

        // Do
        val actual = AllocateEditor.caption(row)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN plain envelope is in the red EXPECT caption drawn as over`() {
        // Prepare
        val expected = listOf(true, false)

        // Do
        val actual = listOf(heldOverRow, heldRow).map { AllocateEditor.captionIsOver(it) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last month chip built EXPECT allocated amount without currency sign`() {
        // Prepare
        val expected = "как в октябре · 50${SEP}000"

        // Do
        val actual = AllocateEditor.lastMonthChip(allocatedBeforeRow, october)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last spent chip built EXPECT spent amount in prepositional month`() {
        // Prepare
        val expected = "потрачено в октябре · 37${SEP}500"

        // Do
        val actual = AllocateEditor.lastSpentChip(allocatedBeforeRow, october)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spent equals allocated last month EXPECT no spent chip`() {
        // Prepare
        val row = allocatedBeforeRow.copy(lastMonthSpent = Money(5_000_000, AMD))
        val expected: String? = null

        // Do
        val actual = AllocateEditor.lastSpentChip(row, october)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN screen opens with an envelope in the red EXPECT focus on it`() {
        // Prepare
        val expected = third

        // Do
        val actual = AllocateEditor.resolveFocus(listOf(firstRow, secondRow, heldOverRow.copy(categoryId = third)), null, 0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN screen opens on a parent with zero own money EXPECT focus on its first subcategory`() {
        // Prepare
        val parent = firstRow.copy(role = EnvelopeRole.Pool)
        val child = secondRow.copy(role = EnvelopeRole.Child)
        val expected = second

        // Do
        val actual = AllocateEditor.resolveFocus(listOf(parent, child), null, 0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN cover chip built EXPECT overspending without currency sign`() {
        // Prepare
        val expected = "покрыть перерасход · 6 ⁠300"

        // Do
        val actual = AllocateEditor.coverChip(overspentRow)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN digit pressed on fresh focus with a saved amount EXPECT digit replaces it`() {
        // Prepare
        val expected = "7"

        // Do
        val actual = AllocateEditor.press("5000", KeypadKey.Digit(7), fresh = true, minorDigits = 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN comma pressed on fresh focus with a saved amount EXPECT zero and comma`() {
        // Prepare
        val expected = "0,"

        // Do
        val actual = AllocateEditor.press("5000", KeypadKey.Comma, fresh = true, minorDigits = 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN double zero pressed on fresh focus with a saved amount EXPECT two zeros appended to it`() {
        // Prepare
        val expected = "500000"

        // Do
        val actual = AllocateEditor.press("5000", KeypadKey.DoubleZero, fresh = true, minorDigits = 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backspace pressed on fresh focus EXPECT one character erased`() {
        // Prepare
        val expected = "500"

        // Do
        val actual = AllocateEditor.press("5000", KeypadKey.Backspace, fresh = true, minorDigits = 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN plus pressed on fresh focus EXPECT it appended to the amount`() {
        // Prepare
        val expected = "5000+"

        // Do
        val actual = AllocateEditor.press("5000", KeypadKey.Plus, fresh = true, minorDigits = 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN digit pressed after the first press EXPECT it appended`() {
        // Prepare
        val expected = "57"

        // Do
        val actual = AllocateEditor.press("5", KeypadKey.Digit(7), fresh = false, minorDigits = 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN digit pressed on fresh focus with an empty field EXPECT plain typing`() {
        // Prepare
        val expected = "7"

        // Do
        val actual = AllocateEditor.press("", KeypadKey.Digit(7), fresh = true, minorDigits = 2)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN own envelope has uncovered subcategories EXPECT cover chip for them plus its own minus`() {
        // Prepare
        val row = firstRow.copy(role = EnvelopeRole.Pool, available = Money(-200_000, AMD), childrenUncovered = Money(100_000, AMD))
        val expected = "покрыть перерасход подкатегорий · 3${SEP}000"

        // Do
        val actual = AllocateEditor.coverChip(row)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN own envelope has no uncovered subcategories but its own minus EXPECT plain cover chip`() {
        // Prepare
        val row = firstRow.copy(role = EnvelopeRole.Pool, available = Money(-200_000, AMD))
        val expected = "покрыть перерасход · 2${SEP}000"

        // Do
        val actual = AllocateEditor.coverChip(row)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN own envelope covered one subcategory EXPECT caption names it`() {
        // Prepare
        val row = firstRow.copy(role = EnvelopeRole.Pool, covered = Money(150_000, AMD), coveredChildren = listOf("Интернет"), groupTotal = Money(1_400_000, AMD))
        val expected = "всего 14${SEP}000\u00A0֏ · покрыл Интернет 1${SEP}500\u00A0֏"

        // Do
        val actual = AllocateEditor.caption(row)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN own envelope covered several subcategories EXPECT caption without names`() {
        // Prepare
        val row = firstRow.copy(role = EnvelopeRole.Pool, covered = Money(150_000, AMD), coveredChildren = listOf("Интернет", "Домофон"), groupTotal = Money(1_400_000, AMD))
        val expected = "всего 14${SEP}000\u00A0֏ · покрыл перерасход 1${SEP}500\u00A0֏"

        // Do
        val actual = AllocateEditor.caption(row)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN parent covered nothing EXPECT caption is the group total`() {
        // Prepare
        val row = firstRow.copy(role = EnvelopeRole.Pool, groupTotal = Money(1_400_000, AMD))
        val expected = "всего 14${SEP}000\u00A0֏"

        // Do
        val actual = AllocateEditor.caption(row)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN parent's own money is negative EXPECT caption about direct overspending`() {
        // Prepare
        val row = firstRow.copy(role = EnvelopeRole.Pool, available = Money(-150_000, AMD), groupTotal = Money(1_400_000, AMD))
        val expected = "перерасход напрямую · 1${SEP}500\u00A0֏"

        // Do
        val actual = AllocateEditor.caption(row)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory stays overspent EXPECT caption says it is not covered`() {
        // Prepare
        val row = firstRow.copy(role = EnvelopeRole.Child, available = Money(-100_000, AMD), covered = Money(500_000, AMD))
        val expected = "перерасход 1${SEP}000\u00A0֏"

        // Do
        val actual = AllocateEditor.caption(row)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory was covered EXPECT caption says so`() {
        // Prepare
        val row = firstRow.copy(role = EnvelopeRole.Child, covered = Money(150_000, AMD))
        val expected = "покрыто родителем 1${SEP}500\u00A0֏"

        // Do
        val actual = AllocateEditor.caption(row)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory in the red is not covered by the parent EXPECT caption marked as over`() {
        // Prepare
        val child = secondRow.copy(role = EnvelopeRole.Child, held = Money(-120_000, AMD))
        val expected = true

        // Do
        val actual = AllocateEditor.captionIsOver(child)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the money of a group is in the red EXPECT its caption tells the total and the minus`() {
        // Prepare
        val expected = "всего 130\u2006\u2060000\u00A0֏ · перерасход напрямую · 4\u2006\u2060100\u00A0֏"

        // Do
        val actual = AllocateEditor.groupCaption(Money(13_000_000, AMD), Money(410_000, AMD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row has last month and a minus EXPECT covering adds to what it has now`() {
        // Prepare
        val row = heldOverRow.copy(allocated = Money(100_000, AMD), lastMonthAllocated = Money(5_000_000, AMD), available = Money(-410_000, AMD))
        val expected = listOf(Money(5_000_000, AMD), Money(510_000, AMD))

        // Do
        val actual = AllocateEditor.quickFills(row, october).map { it.value }

        // Check
        assertEquals(expected, actual)
    }
}
