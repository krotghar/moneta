package app.moneta.feature.operations.table

import androidx.compose.ui.input.key.Key
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.feature.operations.feed.FeedDetail
import app.moneta.feature.operations.feed.FeedRequests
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
        screen.frames()
        val expected = Triple(true, false, "1500")

        // Do
        val covered = screen.has("Закрыть")
        screen.press(Key.Enter)
        val actual = Triple(covered, screen.has("Закрыть"), screen.field(AMOUNT))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Backspace is pressed EXPECT nothing deleted, with Cmd the operation deleted`() {
        // Prepare
        seed()
        show()
        screen.click(screen.cell("first", "Счёт"))
        val expected = 3 to 2

        // Do
        screen.press(Key.Backspace)
        val kept = stand.all().size
        screen.press(Key.Backspace, command = true)
        val actual = kept to stand.all().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the operation of the card is deleted by Del twice EXPECT the current row of the table alive`() {
        // Prepare
        val seed = seedOfOnePayee(LocalDate(2026, 11, 19))
        show()
        screen.click(screen.cell("first", "Счёт"))
        screen.click(screen.cardLine("19 ноя"))
        val expected = setOf(seed.first, seed.third)

        // Do
        screen.press(Key.Delete)
        screen.press(Key.Delete)
        val actual = stand.all().mapTo(mutableSetOf()) { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the operation of the card is deleted elsewhere and Del is pressed EXPECT the other rows alive`() {
        // Prepare
        val seed = seed()
        show(1000)
        screen.click(screen.cell("first", "Счёт"))
        screen.frames()
        stand.run { stand.operations.delete(seed.first) }
        screen.frames()
        val expected = setOf(seed.second, seed.third)

        // Do
        screen.press(Key.Delete)
        val actual = stand.all().mapTo(mutableSetOf()) { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Del is held over the rows EXPECT one operation deleted and the next one by a new press`() {
        // Prepare
        seed()
        show()
        screen.click(screen.cell("first", "Счёт"))
        val expected = 2 to 1

        // Do
        screen.down(Key.Delete)
        screen.frames(4)
        screen.press(Key.DirectionDown)
        repeat(5) {
            screen.down(Key.Delete)
            screen.frames(2)
        }
        val held = stand.all().size
        screen.up(Key.Delete)
        screen.press(Key.Delete)
        val actual = held to stand.all().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a card is opened from another card EXPECT its row current`() {
        // Prepare
        seedOfOnePayee()
        show()
        screen.click(screen.cell("first", "Счёт"))
        val expected = listOf(true, false, false, true)

        // Do
        val before = listOf(screen.isCurrent("first"), screen.isCurrent("second"))
        screen.click(screen.cardLine("19 дек"))
        screen.frames()
        val actual = before + listOf(screen.isCurrent("first"), screen.isCurrent("second"))

        // Check
        assertEquals(expected, actual)
    }

    /** Three operations of one payee: each card lists the other two. */
    private fun seedOfOnePayee(secondDay: LocalDate = december(19)): Seed = stand.run {
        val card = stand.account("Карта")
        val shop = stand.payee("Лавка")
        Seed(
            stand.add(december(20), OperationDetails.Expense(card, 150_000, null, shop), "first"),
            stand.add(secondDay, OperationDetails.Expense(card, 250_000, null, shop), "second"),
            stand.add(december(18), OperationDetails.Expense(card, 350_000, null, shop), "third"),
        )
    }

    @Test
    fun `WHEN amount is double clicked on a compact window EXPECT the field and no card`() {
        // Prepare
        seed()
        show(1000)
        val expected = "1500" to false

        // Do
        screen.doubleClick(screen.cell("first", AMOUNT))
        screen.frames(60)
        val actual = screen.field(AMOUNT) to screen.has("Закрыть")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount is clicked once on a compact window EXPECT the card after the time of a double click`() {
        // Prepare
        seed()
        show(1000)
        val expected = false to true

        // Do
        screen.click(screen.cell("first", AMOUNT))
        val early = screen.has("Закрыть")
        screen.frames(30)
        val actual = early to screen.has("Закрыть")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Del is pressed with a menu open EXPECT nothing deleted`() {
        // Prepare
        seed()
        show()
        screen.click(screen.cell("first", "Счёт"))
        val expected = listOf(3, 3)

        // Do
        screen.longPress(screen.cell("first", "Счёт"))
        screen.press(Key.Delete)
        val overRowMenu = stand.all().size
        screen.press(Key.Escape)
        screen.click("Декабрь 2026")
        screen.press(Key.Delete)
        val actual = listOf(overRowMenu, stand.all().size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the operation of an open menu is gone EXPECT the menu closed and the keys to work`() {
        // Prepare
        val seed = seed()
        show()
        screen.longPress(screen.cell("first", "Счёт"))
        stand.run { stand.operations.delete(seed.first) }
        screen.frames()
        val expected = "Ноябрь 2026"
        stand.run { stand.add(LocalDate(2026, 11, 3), OperationDetails.Expense(stand.account("Старый"), 100, null, null)) }
        screen.frames()

        // Do
        screen.press(Key.LeftBracket)
        val actual = shownMonth()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a view is chosen with a typed amount EXPECT it written before the row goes`() {
        // Prepare
        val seed = seed()
        show()
        screen.doubleClick(screen.cell("first", AMOUNT))
        screen.type("700")
        val expected = 70_000L

        // Do
        screen.click("Ждут «Провести» 0")
        screen.frames()
        val actual = amount(seed.first)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the panel changes the account with a typed amount EXPECT it written before the row goes`() {
        // Prepare
        val seed = seed()
        // With a row of its own: an empty table would leave the screen, and it writes by itself then.
        val other = stand.run { stand.account("Другой").also { stand.add(december(5), OperationDetails.Expense(it, 100, null, null)) } }
        show()
        screen.doubleClick(screen.cell("first", AMOUNT))
        screen.type("700")
        val expected = 70_000L to null

        // Do
        stand.koin.get<FeedRequests>().selectAccount(other)
        screen.frames()
        val actual = amount(seed.first) to screen.row("first")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter follows a click at once on a compact window EXPECT the field and no card over it`() {
        // Prepare
        seed()
        show(1000)
        screen.click(screen.cell("first", "Счёт"))
        val expected = "1500" to false

        // Do
        screen.press(Key.Enter)
        screen.frames(30)
        val actual = screen.field(AMOUNT) to screen.has("Закрыть")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the window gets too narrow for the edited comment EXPECT it written`() {
        // Prepare
        val seed = seed()
        show(1440)
        screen.doubleClick(screen.cell("first", "Комментарий"))
        screen.type("typed")
        val expected = "typed"

        // Do
        screen.resize(1280)
        screen.frames()
        val actual = stand.stored(seed.first)?.comment

        // Check
        assertEquals(expected, actual)
    }
}
