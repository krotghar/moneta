package app.moneta.feature.operations.table

import androidx.compose.ui.input.key.Key
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.feature.operations.feed.FeedDetail
import app.moneta.feature.operations.feed.FeedRequests
import app.moneta.feature.operations.feed.NewOperation
import app.moneta.testing.SwingThreadRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.datetime.LocalDate
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val FORM = "Изменить операцию"
private const val AMOUNT = "Сумма"
private const val MENU = "Категория: начните печатать"

class OperationsTableEditTest {
    @get:Rule
    val swing = SwingThreadRule()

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
    fun `WHEN a bracket follows the Enter that opens the form with no frame EXPECT the month kept`() {
        // Prepare
        val seed = seed()
        stand.run {
            stand.operations.markReconciled(setOf(seed.first))
            stand.add(LocalDate(2026, 11, 3), OperationDetails.Expense(stand.account("Старый"), 100, null, null))
        }
        show()
        screen.click(screen.cell("first", AMOUNT))
        val expected = true to "Декабрь 2026"

        // Do
        screen.down(Key.Enter)
        screen.down(Key.LeftBracket)
        screen.frames(60)
        val actual = screen.has(FORM) to shownMonth()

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
        screen.click("Разнести · 3")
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
        screen.click("Ждут «Провести» · 0")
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

    /** The card of «first» is open over the table of a compact window, and «second» has just been clicked, without a frame since. */
    private fun clickOverCard(): Seed {
        val seed = seed()
        show(1000)
        screen.click(screen.cell("first", "Счёт"))
        screen.frames(30)
        screen.clickAtOnce(screen.cell("second", "Дата"))
        return seed
    }

    @Test
    fun `WHEN Del follows a click over the card of another row EXPECT the clicked one deleted and nothing by the next press`() {
        // Prepare
        val seed = clickOverCard()
        val expected = setOf(seed.first, seed.third) to ""

        // Do
        screen.press(Key.Delete)
        screen.press(Key.Delete)
        screen.frames(30)
        val left = stand.all().map { it.id }.toSet()
        val actual = left to screen.cardComment().orEmpty()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter follows a click over the card of another row EXPECT the amount of the clicked one`() {
        // Prepare
        clickOverCard()
        val expected = "2500" to false

        // Do
        screen.press(Key.Enter)
        screen.frames(30)
        val actual = screen.field(AMOUNT) to screen.has("Закрыть")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN C follows a click over the card of another row EXPECT the category of the clicked one`() {
        // Prepare
        val food = stand.run { stand.category("Еда") }
        val seed = clickOverCard()
        val expected = listOf(null, food)

        // Do
        screen.press(Key.C)
        screen.click("Еда")
        val actual = listOf(seed.first, seed.second).map { (stand.stored(it)!!.details as OperationDetails.Expense).categoryId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Del follows a click with no card EXPECT the card of the deleted one never opened`() {
        // Prepare
        seed()
        show(1000)
        screen.clickAtOnce(screen.cell("first", "Счёт"))
        val expected = false

        // Do
        screen.down(Key.Delete)
        val actual = (1..40).any {
            screen.frames(1)
            screen.has("Закрыть")
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new operation follows a click at once EXPECT the line kept open and no card over it`() {
        // Prepare
        seed()
        show(1000)
        screen.clickAtOnce(screen.cell("first", "Счёт"))
        val expected = "" to null

        // Do
        stand.koin.get<FeedRequests>().newOperation(NewOperation.Line)
        screen.frames(60)
        val actual = screen.field("Кому или от кого") to screen.cardComment()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a date and a planned row are double clicked on a compact window EXPECT their cards`() {
        // Prepare
        seed()
        stand.run {
            stand.koin.get<RecurringOperationRepository>().create(
                RecurringOperationInput(
                    OperationDetails.Expense(stand.account("Другой"), 500_000, null, null), "аренда",
                    RecurrenceRule(december(20), december(20), PeriodUnit.MONTH, 1), null,
                ),
            )
        }
        show(1000)
        val expected = listOf("first", null) to true

        // Do
        screen.doubleClick(screen.cell("first", "Дата"))
        screen.frames(30)
        val ofDate = screen.cardComment()
        screen.press(Key.Escape)
        screen.doubleClick(screen.cell("аренда", "Дата"))
        screen.frames(30)
        val actual = listOf(ofDate, screen.cardComment()) to screen.has("Провести")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the summary changes the filter with a typed amount EXPECT it written before the row goes`() {
        // Prepare
        val id = stand.run {
            val card = stand.account("Карта")
            stand.add(december(21), OperationDetails.Expense(card, 500, stand.category("Еда"), null), "food")
            stand.add(december(20), OperationDetails.Expense(card, 150_000, null, null), "first")
        }
        show()
        screen.doubleClick(screen.cell("first", AMOUNT))
        screen.type("700")
        screen.clickKeepingFocus("Закрыть")
        val expected = Triple("700", 70_000L, null)

        // Do
        val typed = screen.field(AMOUNT)
        screen.clickKeepingFocus("Еда")
        val actual = Triple(typed, amount(id), screen.row("first"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Cmd is released between two presses of Backspace EXPECT both to delete`() {
        // Prepare
        seed()
        show()
        screen.click(screen.cell("first", "Счёт"))
        val expected = 1

        // Do
        repeat(2) {
            // The release of Backspace itself does not come on a Mac.
            screen.down(Key.MetaLeft)
            screen.down(Key.Backspace, command = true)
            screen.frames()
            screen.up(Key.MetaLeft)
            screen.press(Key.DirectionDown)
        }
        val actual = stand.all().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the usual category is of a group named like another category EXPECT the typed name taken by Enter`() {
        // Prepare
        val (id, sport) = stand.run {
            val card = stand.account("Карта")
            val transport = stand.category("Транспорт")
            stand.category("Транспорт", parent = transport)
            val taxi = stand.category("Такси", parent = transport)
            val group = stand.category("Спорт")
            stand.category("Бассейн", parent = group)
            val sport = stand.category("Спорт", parent = stand.category("Здоровье"))
            val driver = stand.payee("Водитель")
            stand.add(december(10), OperationDetails.Expense(card, 100, taxi, driver), "usual")
            stand.add(december(20), OperationDetails.Expense(card, 100, null, driver), "first") to sport
        }
        show()
        screen.click(screen.cell("first", "Счёт"))
        val expected = sport

        // Do
        screen.press(Key.C)
        screen.type("спорт")
        screen.press(Key.Enter)
        screen.frames()
        val actual = (stand.stored(id)!!.details as OperationDetails.Expense).categoryId

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z follows Del or a category taken by Enter before it is written EXPECT that very edit taken back`() {
        // Prepare
        val seed = seed()
        show()
        screen.doubleClick(screen.cell("third", AMOUNT))
        screen.type("900")
        screen.press(Key.Enter)
        screen.frames()
        val expected = listOf(90_000L to 3, 90_000L to 3)

        // Do
        screen.click(screen.cell("first", "Счёт"))
        screen.down(Key.Delete)
        screen.down(Key.Z, command = true)
        screen.frames(40)
        val afterDel = amount(seed.third) to stand.all().size
        screen.up(Key.Delete)
        screen.up(Key.Z, command = true)
        val food = stand.run { stand.category("Еда") }
        screen.click(screen.cell("first", "Счёт"))
        screen.press(Key.C)
        screen.type("еда")
        val gate = CompletableDeferred<Unit>()
        stand.writeGate = gate
        screen.down(Key.Enter)
        // The menu leaves with the next frame: until then the keys are its own.
        screen.frames(4)
        screen.down(Key.Z, command = true)
        gate.complete(Unit)
        screen.frames(40)
        val category = (stand.stored(seed.first)!!.details as OperationDetails.Expense).categoryId
        val actual = listOf(afterDel, amount(seed.third) to (if (category == food) 0 else stand.all().size))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z comes with nothing under way EXPECT the last edit taken back by the shell`() {
        // Prepare
        val seed = seed()
        show()
        screen.doubleClick(screen.cell("third", AMOUNT))
        screen.type("900")
        screen.press(Key.Enter)
        screen.frames()
        val expected = 350_000L

        // Do
        screen.press(Key.Z, command = true)
        val actual = amount(seed.third)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z follows Enter in an amount while it is written EXPECT that very edit taken back`() {
        // Prepare
        val seed = seed()
        show()
        screen.doubleClick(screen.cell("third", AMOUNT))
        screen.type("900")
        screen.press(Key.Enter)
        screen.frames()
        screen.doubleClick(screen.cell("first", AMOUNT))
        screen.type("700")
        val gate = CompletableDeferred<Unit>()
        stand.writeGate = gate
        val expected = 150_000L to 90_000L

        // Do
        screen.press(Key.Enter)
        // Out of the cell that has opened: a field in edit keeps the combination.
        screen.press(Key.Escape)
        screen.down(Key.Z, command = true)
        screen.frames()
        gate.complete(Unit)
        screen.frames(40)
        val actual = amount(seed.first) to amount(seed.third)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter and Ctrl+Z come in one frame after an amount EXPECT that very edit taken back`() {
        // Prepare
        val seed = seed()
        show()
        screen.doubleClick(screen.cell("third", AMOUNT))
        screen.type("900")
        screen.press(Key.Enter)
        screen.frames()
        screen.doubleClick(screen.cell("first", AMOUNT))
        screen.type("700")
        val gate = CompletableDeferred<Unit>()
        stand.writeGate = gate
        val expected = 150_000L to 90_000L

        // Do
        screen.down(Key.Enter)
        screen.down(Key.Z, command = true)
        screen.frames()
        gate.complete(Unit)
        screen.frames(40)
        val actual = amount(seed.first) to amount(seed.third)

        // Check
        assertEquals(expected, actual)
    }

    /** Five rows of a compact window, «row0» on top with its card open. */
    private fun openRows(width: Int = 1000): List<OperationId> {
        val ids = stand.run {
            val card = stand.account("Карта")
            List(5) { stand.add(december(20 - it), OperationDetails.Expense(card, 100_000L * (it + 1), null, null), "row$it") }
        }
        show(width)
        screen.click(screen.cell("row0", "Дата"))
        screen.frames(30)
        return ids
    }

    private fun category(id: OperationId) = (stand.stored(id)!!.details as OperationDetails.Expense).categoryId

    @Test
    fun `WHEN the arrow moves over an open card EXPECT the card and the keys to follow the marked row`() {
        // Prepare
        val food = stand.run { stand.category("Еда") }
        val expected = List(2) { Triple("row1", listOf(null, food), true) }

        // Do
        val actual = listOf(1000, 1440).map { width ->
            if (::screen.isInitialized) screen.close()
            val ids = openRows(width)
            screen.press(Key.DirectionDown)
            val shown = screen.cardComment()
            screen.press(Key.C)
            screen.type("еда")
            screen.press(Key.Enter)
            val result = Triple(shown.orEmpty(), ids.take(2).map(::category), screen.isCurrent("row1"))
            ids.forEach { stand.run { stand.operations.delete(it) } }
            result
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN keys follow the arrows without a frame EXPECT them to act on the row the arrows came to`() {
        // Prepare
        val food = stand.run { stand.category("Еда") }
        val ids = openRows()
        val expected = listOf(null, null, food, null, null)

        // Do
        screen.down(Key.DirectionDown)
        screen.down(Key.DirectionDown)
        screen.down(Key.C)
        screen.frames()
        screen.type("еда")
        screen.press(Key.Enter)
        val actual = ids.map(::category)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Del and Enter follow the arrow over an open card EXPECT the marked row deleted and edited`() {
        // Prepare
        val ids = openRows()
        val expected = Triple(ids - ids[1], "3000", ids[0])

        // Do
        screen.press(Key.DirectionDown)
        screen.press(Key.Delete)
        val left = stand.all().map { it.id }
        screen.click(screen.cell("row0", "Дата"))
        screen.frames(30)
        screen.press(Key.DirectionDown)
        screen.press(Key.Enter)
        val actual = Triple(left, screen.field(AMOUNT), stand.all().first().id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rows are sorted out one after another over an open card EXPECT each its own category`() {
        // Prepare
        val names = listOf("Аптека", "Бассейн", "Такси", "Одежда")
        val categories = stand.run { names.map { stand.category(it) } }
        val ids = openRows()
        val expected = listOf(null) + categories

        // Do
        names.forEach { name ->
            screen.press(Key.DirectionDown)
            screen.press(Key.C)
            screen.type(name)
            screen.press(Key.Enter)
        }
        val actual = ids.map(::category)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the arrows move with the card closed EXPECT it closed and the keys on the marked row`() {
        // Prepare
        val ids = openRows()
        screen.press(Key.Escape)
        val expected = false to ids - ids[1]

        // Do
        screen.press(Key.DirectionDown)
        val opened = screen.has("Закрыть")
        screen.press(Key.Delete)
        val actual = opened to stand.all().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another row is marked over an edited form and the user stays EXPECT the mark back and the keys silent`() {
        // Prepare
        val expected = List(2) { Triple(true, true, 5) }

        // Do
        val actual = listOf(1000, 1440).map { width ->
            if (::screen.isInitialized) screen.close()
            val ids = openRows(width)
            screen.close()
            screen = TableScreen(stand, width, start = FeedDetail.Edit(ids[0]))
            screen.press(Key.Seven)
            screen.click(screen.cell("row1", "Дата"))
            screen.click("Остаться")
            screen.frames()
            screen.press(Key.Delete)
            screen.press(Key.C)
            val result = Triple(screen.isCurrent("row0"), screen.has(FORM), stand.all().size)
            ids.forEach { stand.run { stand.operations.delete(it) } }
            result
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a key follows a click on another operation of the payee without a frame EXPECT nothing until its row is marked`() {
        // Prepare
        val seed = seedOfOnePayee()
        show(1000)
        screen.click(screen.cell("first", "Дата"))
        screen.frames(30)
        val expected = true to setOf(seed.first, seed.third)

        // Do
        screen.clickAtOnce(screen.cardLine("19 дек"))
        screen.down(Key.Delete)
        screen.up(Key.Delete)
        screen.frames()
        val unhurt = stand.all().size == 3
        screen.press(Key.Delete)
        val actual = unhurt to stand.all().map { it.id }.toSet()

        // Check
        assertEquals(expected, actual)
    }

    /** «second» of another month is on the card, the mark is on «first», which is clicked just now. */
    private fun clickMarkedUnderUnlistedCard(): Seed {
        val seed = seedOfOnePayee(LocalDate(2026, 11, 19))
        show(1000)
        screen.click(screen.cell("first", "Дата"))
        screen.frames(30)
        screen.click(screen.cardLine("19 ноя"))
        screen.frames(30)
        check(screen.cardComment() == "second" && screen.isCurrent("first"))
        screen.clickAtOnce(screen.cell("first", "Дата"))
        return seed
    }

    @Test
    fun `WHEN Del follows a click on the marked row under a card the list has no row for EXPECT the clicked one deleted`() {
        // Prepare
        val seed = clickMarkedUnderUnlistedCard()
        val expected = setOf(seed.second, seed.third)

        // Do
        screen.press(Key.Delete)
        val actual = stand.all().map { it.id }.toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN C follows a click on the marked row under a card the list has no row for EXPECT the category of the clicked one`() {
        // Prepare
        val food = stand.run { stand.category("Еда") }
        val seed = clickMarkedUnderUnlistedCard()
        val expected = listOf(food, null)

        // Do
        screen.press(Key.C)
        screen.type("еда")
        screen.press(Key.Enter)
        val actual = listOf(seed.first, seed.second).map(::category)

        // Check
        assertEquals(expected, actual)
    }

    /** The messages without the names of the operations. */
    private fun told() = screen.texts().filter { it.startsWith("Не записано") }.map { it.substringBefore(" \u2014") }

    @Test
    fun `WHEN the user leaves with a refused paste and comes back EXPECT nothing written and the paste told once`() {
        // Prepare
        val seed = seed()
        show()
        screen.doubleClick(screen.cell("first", AMOUNT))
        val expected = Triple(150_000L, emptyList<String>(), listOf("Не записано: 11000 12000"))

        // Do
        screen.type("11000\n12000")
        screen.leave()
        val away = told()
        screen.comeBack()
        val actual = Triple(amount(seed.first), away, told())

        // Check
        assertEquals<Triple<Long, List<String>, List<String>>>(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z follows a refused paste EXPECT the amount written before it kept`() {
        // Prepare
        val seed = seed()
        show()
        screen.doubleClick(screen.cell("first", AMOUNT))
        screen.type("700")
        screen.press(Key.Enter)
        val expected = Triple(70_000L, "2500", emptyList<String>())

        // Do
        screen.type("11000\n12000")
        screen.press(Key.Z, command = true)
        val actual = Triple(amount(seed.first), screen.field(AMOUNT), told())

        // Check
        assertEquals<Triple<Long, String?, List<String>>>(expected, actual)
    }

    @Test
    fun `WHEN the card is pressed with a cell in edit EXPECT the amount written and the cell closed`() {
        // Prepare
        val seed = seed()
        show()
        screen.doubleClick(screen.cell("first", AMOUNT))
        screen.type("700")
        val expected = 70_000L to null

        // Do
        screen.click(screen.cardLine("Метки"))
        val actual = amount(seed.first) to screen.field(AMOUNT)

        // Check
        assertEquals<Pair<Long, String?>>(expected, actual)
    }
}
