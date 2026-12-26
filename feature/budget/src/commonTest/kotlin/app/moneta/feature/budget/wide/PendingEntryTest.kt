package app.moneta.feature.budget.wide

import androidx.compose.ui.input.key.Key
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.feature.budget.state.AllocationInput
import app.moneta.feature.budget.state.BudgetRow
import app.moneta.feature.budget.state.BudgetRowKey
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val january = YearMonth(2027, 1)
private val zero = Money(0, CurrencyCode("AMD"))
private val food = BudgetRowKey.Envelope(CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000c1")))
private val rent = BudgetRowKey.Envelope(CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000c2")))
private val taxi = BudgetRowKey.Envelope(CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000c3")))
private val group = BudgetRowKey.Group(CategoryId(Uuid.parse("00000000-0000-0000-0000-0000000000c4")))

private val foodRow = BudgetRow(
    food, january, "Food", null, false, zero, zero, zero, zero, zero, zero, null, emptyList(), null, null, false, true, null,
)
private val rentRow = foodRow.copy(key = rent, name = "Rent")
private val taxiRow = foodRow.copy(key = taxi, name = "Taxi")
private val groupRow = foodRow.copy(key = group, name = "Home", editable = false, collapsed = false)
private val rows = listOf(foodRow, groupRow, rentRow, taxiRow)

private val digitKeys = listOf(Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)

private const val DIGITS = "0123456789"

class PendingEntryTest {

    private val entry = PendingEntry(january, food)

    private fun type(text: String) = text.forEach { entry.press(if (it in DIGITS) digitKeys[it - '0'] else Key.Comma, it, false) }

    private fun press(key: Key, shift: Boolean = false) = entry.press(key, null, shift)

    private fun resolve(abandoned: Boolean = false) = entry.resolve(null, 0, abandoned) { rows }

    @Test
    fun `WHEN fields finished by every finishing key EXPECT each amount in the row the key leads to`() {
        // Prepare
        type("1")
        press(Key.Enter)
        type("2")
        press(Key.DirectionDown)
        type("3")
        press(Key.DirectionUp)
        type("4")
        press(Key.Tab, shift = true)
        type("5")
        val expected = PendingOutcome(
            listOf(
                foodRow to AllocationInput.Set(1), rentRow to AllocationInput.Set(2), taxiRow to AllocationInput.Set(3),
                rentRow to AllocationInput.Set(4),
            ),
            foodRow, "5", emptyList(),
        )

        // Do
        val actual = resolve()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another row clicked EXPECT the typed amount left in its row and the typing moved`() {
        // Prepare
        type("1")
        entry.click(food)
        type("2")
        entry.click(taxi)
        type("3")
        press(Key.Enter)
        val expected = PendingOutcome(listOf(foodRow to AllocationInput.Set(12), taxiRow to AllocationInput.Set(3)), null, "", emptyList())

        // Do
        val actual = resolve()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN undone EXPECT the open text dropped first, then the last finished amount with its place kept`() {
        // Prepare
        type("1")
        press(Key.Enter)
        type("2")
        press(Key.Enter)
        type("3")
        val expected = listOf(
            PendingOutcome(listOf(foodRow to AllocationInput.Set(1), rentRow to AllocationInput.Set(2)), taxiRow, "", emptyList()),
            PendingOutcome(listOf(foodRow to AllocationInput.Set(1)), taxiRow, "", emptyList()),
        )

        // Do
        entry.undo()
        val first = resolve()
        entry.undo()
        val actual = listOf(first, resolve())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a text is no amount EXPECT its field opened and the amounts after it left out`() {
        // Prepare
        type("45,000")
        press(Key.Enter)
        type("3000")
        press(Key.Enter)
        type("7")
        val expected = PendingOutcome(emptyList(), foodRow, "45,000", listOf(Unwritten(rentRow, "3000"), Unwritten(taxiRow, "7")))

        // Do
        val actual = resolve()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the month is not going to be shown EXPECT every typed amount left out`() {
        // Prepare
        type("1")
        press(Key.Enter)
        press(Key.Enter)
        type("2")
        val expected = PendingOutcome(emptyList(), null, "", listOf(Unwritten(foodRow, "1"), Unwritten(taxiRow, "2")))

        // Do
        val actual = resolve(abandoned = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN typing goes past the last row or into a row without edits EXPECT it left out`() {
        // Prepare
        entry.click(taxi)
        type("1")
        press(Key.Enter)
        type("2")
        entry.click(group)
        type("3")
        press(Key.Enter)
        val expected = PendingOutcome(
            listOf(taxiRow to AllocationInput.Set(1)), null, "", listOf(Unwritten(null, "2"), Unwritten(groupRow, "3")),
        )

        // Do
        val actual = resolve()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a typed text erased and finished EXPECT zero written, and nothing for an untouched field`() {
        // Prepare
        type("1")
        press(Key.Backspace)
        press(Key.Enter)
        press(Key.Enter)
        val expected = PendingOutcome(listOf(foodRow to AllocationInput.Set(0)), taxiRow, "", emptyList())

        // Do
        val actual = resolve()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the first key comes EXPECT typing begun only by an opening key or an amount character on an envelope`() {
        // Prepare
        val expected = listOf(true, true, true, false, false, false, false)

        // Do
        val actual = listOf(
            PendingEntry.start(january, food, Key.Enter, null),
            PendingEntry.start(january, null, Key.F2, null),
            PendingEntry.start(january, food, Key.Five, '5'),
            PendingEntry.start(january, null, Key.Five, '5'),
            PendingEntry.start(january, group, Key.Enter, null),
            PendingEntry.start(january, group, Key.Five, '5'),
            PendingEntry.start(january, food, Key.RightBracket, ']'),
        ).map { it != null }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amounts not written EXPECT them told with their envelopes`() {
        // Prepare
        val expected = "Не записано: 45,000 \u2014 Food, 3000"

        // Do
        val actual = notWrittenText(listOf("Food" to "45,000", null to "3000"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the row the typing already stands in is clicked EXPECT one amount, undone as a whole`() {
        // Prepare
        type("5")
        press(Key.Enter)
        type("7")
        entry.click(rent)
        type("8")
        val expected = listOf(
            PendingOutcome(listOf(foodRow to AllocationInput.Set(5)), rentRow, "78", emptyList()),
            PendingOutcome(listOf(foodRow to AllocationInput.Set(5)), rentRow, "", emptyList()),
        )

        // Do
        val typed = resolve()
        entry.undo()
        val actual = listOf(typed, resolve())

        // Check
        assertEquals(expected, actual)
    }
}
