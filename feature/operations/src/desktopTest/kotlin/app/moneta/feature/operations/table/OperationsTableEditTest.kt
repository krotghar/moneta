package app.moneta.feature.operations.table

import androidx.compose.ui.input.key.Key
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.feature.operations.feed.FeedDetail
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val FORM = "Изменить операцию"
private const val AMOUNT = "Сумма"
private const val MENU = "Категория: начните печатать"

class OperationsTableEditTest {
    private val stand = TableStand()
    private lateinit var screen: TableScreen

    @AfterTest
    fun tearDown() {
        screen.close()
        stand.close()
    }

    private fun show(width: Int = 1440, start: FeedDetail? = null) {
        screen = TableScreen(stand, width, start = start)
    }

    private class Seed(val first: OperationId, val second: OperationId, val third: OperationId)

    /** Newest first: 1 500, 2 500, 3 500. */
    private fun seed(second: (card: AccountId, cash: AccountId) -> OperationDetails = { card, _ ->
        OperationDetails.Expense(card, 250_000, null, null)
    }): Seed = stand.run {
        val card = stand.account("Карта")
        val cash = stand.account("Наличные")
        Seed(
            stand.add(december(20), OperationDetails.Expense(card, 150_000, null, null), "first"),
            stand.add(december(19), second(card, cash), "second"),
            stand.add(december(18), OperationDetails.Expense(card, 350_000, null, null), "third"),
        )
    }

    private fun amount(id: OperationId): Long = (stand.stored(id)!!.details as OperationDetails.Expense).amountMinor

    @Test
    fun `WHEN amount is typed and Enter pressed EXPECT it written and the next row in edit`() {
        // Prepare
        val seed = seed()
        show()
        screen.doubleClick(screen.cell("first", AMOUNT))
        val expected = Triple("1500", 70_000L, "2500")

        // Do
        val opened = screen.field(AMOUNT)
        screen.type("700")
        screen.press(Key.Enter)
        val actual = Triple(opened, amount(seed.first), screen.field(AMOUNT))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc is pressed in a cell EXPECT nothing written`() {
        // Prepare
        val seed = seed()
        show()
        screen.doubleClick(screen.cell("first", AMOUNT))
        screen.type("700")
        val expected = Triple(150_000L, null, true)

        // Do
        screen.press(Key.Escape)
        val actual = Triple(amount(seed.first), screen.field(AMOUNT), screen.has("Закрыть"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount is edited in the table sorted by amount EXPECT the row that was next opened`() {
        // Prepare
        val seed = seed()
        show()
        screen.click(AMOUNT)
        screen.doubleClick(screen.cell("third", AMOUNT))
        val expected = 10_000L to "2500"

        // Do
        screen.type("100")
        screen.press(Key.Enter)
        val actual = amount(seed.third) to screen.field(AMOUNT)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter goes down over a transfer EXPECT it skipped`() {
        // Prepare
        seed { card, cash -> OperationDetails.Transfer(card, 250_000, cash, 250_000, null) }
        show()
        screen.doubleClick(screen.cell("first", AMOUNT))
        val expected = "3500"

        // Do
        screen.press(Key.Enter)
        val actual = screen.field(AMOUNT)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount of a reconciled operation is double clicked EXPECT the form opened`() {
        // Prepare
        val seed = seed()
        stand.run { stand.operations.markReconciled(setOf(seed.first)) }
        show()
        val expected = Triple(null, true, true)

        // Do
        screen.doubleClick(screen.cell("first", AMOUNT))
        val actual = Triple(screen.field(AMOUNT), screen.has(FORM), stand.stored(seed.first)!!.reconciled)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount is not a number EXPECT the field kept`() {
        // Prepare
        val seed = seed()
        show()
        screen.doubleClick(screen.cell("first", AMOUNT))
        val expected = "0" to 150_000L

        // Do
        screen.type("0")
        screen.press(Key.Enter)
        val actual = screen.field(AMOUNT) to amount(seed.first)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee cell without a payee is opened EXPECT an empty field`() {
        // Prepare
        seed()
        show()
        val expected = ""

        // Do
        screen.doubleClick(screen.cell("first", "Получатель"))
        val actual = screen.field("Получатель")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category is chosen in the uncategorized view EXPECT the row gone and the next one taken by the arrow`() {
        // Prepare
        val (seed, food) = stand.run {
            stand.startBudget()
            stand.category("Еда")
        }.let { seed() to it }
        show()
        screen.click("Разнести 3")
        screen.click(screen.cell("first", "Категория"))
        screen.click("Еда")
        val gone = screen.row("first")
        val expected = listOf(null, food, "2500")

        // Do
        screen.press(Key.DirectionDown)
        screen.press(Key.Enter)
        val actual = listOf(gone, (stand.stored(seed.first)!!.details as OperationDetails.Expense).categoryId, screen.field(AMOUNT))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN C is pressed EXPECT the menu for the operation of the card`() {
        // Prepare
        val (seed, food) = stand.run { stand.category("Еда") }.let { seed() to it }
        show(start = FeedDetail.Operation(seed.second))
        val expected = Triple(true, null, food)

        // Do
        screen.press(Key.C)
        val opened = screen.has(MENU)
        screen.click("Еда")
        fun category(id: OperationId) = (stand.stored(id)!!.details as OperationDetails.Expense).categoryId
        val actual = Triple(opened, category(seed.first), category(seed.second))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Backspace is pressed with the form open EXPECT nothing deleted and the month kept`() {
        // Prepare
        val seed = seed()
        stand.run { stand.add(LocalDate(2026, 11, 3), OperationDetails.Expense(stand.account("Старый"), 100, null, null)) }
        show(start = FeedDetail.Edit(seed.first))
        screen.press(Key.Backspace)
        screen.click(screen.bounds("Операции").center)
        val expected = listOf(true, true, 4, "Декабрь 2026")

        // Do
        screen.press(Key.Backspace)
        screen.press(Key.Delete)
        screen.press(Key.LeftBracket)
        val actual = listOf(screen.has(FORM), screen.guard.formOpen, stand.all().size, shownMonth())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Del is pressed EXPECT one undo step that brings the operation back`() {
        // Prepare
        seed()
        show()
        screen.click(screen.cell("first", "Счёт"))
        val expected = listOf(2, 3, 3)

        // Do
        screen.press(Key.Delete)
        val deleted = stand.all().size
        stand.run { stand.undo.undoLast() }
        screen.frames()
        val undone = stand.all().size
        stand.run { stand.undo.undoLast() }
        screen.frames()
        val actual = listOf(deleted, undone, stand.all().size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN bracket is pressed during a search EXPECT the month unchanged`() {
        // Prepare
        seed()
        stand.run { stand.add(LocalDate(2026, 11, 3), OperationDetails.Expense(stand.account("Старый"), 100, null, null), "november") }
        show()
        screen.press(Key.Slash)
        screen.type("first")
        screen.press(Key.Enter)
        val expected = listOf("Всё время", "Декабрь 2026", "Ноябрь 2026")

        // Do
        screen.press(Key.LeftBracket)
        val searching = shownMonth()
        screen.click("Очистить")
        screen.press(Key.Escape)
        val cleared = shownMonth()
        screen.press(Key.LeftBracket)
        val actual = listOf(searching, cleared, shownMonth())

        // Check
        assertEquals(expected, actual)
    }

    private fun shownMonth(): String? = screen.texts().firstOrNull { it == "Всё время" || it.endsWith(" 2026") }

    @Test
    fun `WHEN amount is edited from the keyboard on a compact window EXPECT the card closed over the cell`() {
        // Prepare
        seed()
        show(1000)
        screen.click(screen.cell("first", "Счёт"))
        val expected = Triple(true, false, "1500")

        // Do
        val covered = screen.has("Закрыть")
        screen.press(Key.Enter)
        val actual = Triple(covered, screen.has("Закрыть"), screen.field(AMOUNT))

        // Check
        assertEquals(expected, actual)
    }
}
