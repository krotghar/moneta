package app.moneta.feature.operations.table

import kotlinx.coroutines.CompletableDeferred
import app.moneta.core.designsystem.component.MtShortcut
import androidx.compose.ui.input.key.Key
import app.moneta.core.model.common.AppCalendar
import app.moneta.core.model.operation.OperationDetails
import app.moneta.feature.operations.feed.FeedDetail
import app.moneta.feature.operations.feed.FeedRequests
import app.moneta.testing.SwingThreadRule
import kotlinx.datetime.todayIn
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock

private const val FORM = "Новая операция"
private const val PAYEE = "Кому или от кого"
private val kinds = listOf("Расход", "Доход", "Перевод", "Долг")

class NewOperationCardTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val stand = TableStand()
    private lateinit var screen: TableScreen
    private val card by lazy { stand.run { stand.account("Карта") } }
    private val cash by lazy { stand.run { stand.account("Наличные") } }

    @AfterTest
    fun tearDown() {
        screen.close()
        stand.close()
    }

    private fun show(width: Int = 1440, touch: Boolean = false) {
        // The forms take the day from the clock of the device.
        val today = Clock.System.todayIn(AppCalendar.timeZone)
        stand.day.value = today
        val accounts = listOf(card, cash)
        stand.run {
            stand.payee("Арам")
            stand.add(today, OperationDetails.Expense(accounts.first(), 100_000, stand.category("Кафе"), null), "first")
        }
        screen = TableScreen(stand, width, touch = touch)
    }

    private fun ask() {
        stand.koin.get<FeedRequests>().newOperation()
        screen.frames(60)
    }

    private fun choose(kind: String) {
        screen.click(kind)
        screen.frames(60)
    }

    private fun added(): List<OperationDetails> = stand.all().filter { it.comment != "first" }.map { it.details }

    @Test
    fun `WHEN a new operation is asked EXPECT the form with every kind and the keys in its amount`() {
        // Prepare
        show()
        val expected = listOf<Any?>(true, true, null, listOf(700L))

        // Do
        ask()
        val form = listOf(screen.has(FORM), kinds.all(screen::has), screen.field(PAYEE))
        screen.press(Key.Seven)
        screen.press(Key.Enter)
        val actual = form + listOf(added().map { (it as OperationDetails.Expense).amountMinor })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation is saved in the form EXPECT the card closed and its row in the table`() {
        // Prepare
        show(1000)
        ask()
        choose("Доход")
        val expected = Triple(1, false, true)

        // Do
        screen.press(Key.Seven)
        screen.press(Key.Enter)
        screen.frames(60)
        val actual = Triple(added().filterIsInstance<OperationDetails.Income>().size, screen.has(FORM), screen.row("+7") != null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a transfer is chosen EXPECT the transfer between the accounts`() {
        // Prepare
        show()
        ask()
        val expected = listOf<OperationDetails>(OperationDetails.Transfer(card, 700, cash, 700, null))

        // Do
        choose("Перевод")
        screen.press(Key.Seven)
        screen.press(Key.Enter)
        val actual = added()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a debt is chosen after an amount EXPECT it kept and one debt written`() {
        // Prepare
        show()
        ask()
        screen.press(Key.Seven)
        choose("Долг")
        val expected = listOf<Any?>(true, true, 1, 700L, false)

        // Do
        val typed = screen.has("7")
        val switch = kinds.all(screen::has)
        screen.click("Как зовут")
        screen.frames()
        screen.type("Ашот")
        screen.click("Сохранить")
        screen.frames(60)
        val debts = added().filterIsInstance<OperationDetails.Debt>()
        val actual = listOf(typed, switch, added().size, debts.single().amountMinor, screen.has(FORM))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the user comes back from the debt EXPECT the amount typed there`() {
        // Prepare
        show()
        ask()
        choose("Долг")
        screen.type("1500+300")
        val expected = listOf<OperationDetails>(OperationDetails.Income(card, 180_000, null, null))

        // Do
        choose("Доход")
        screen.press(Key.Enter)
        val actual = added()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the debt has another account EXPECT it kept on the way back and to the debt again`() {
        // Prepare
        show()
        ask()
        choose("Долг")
        screen.type("5")
        screen.click("Карта")
        screen.frames()
        screen.clickInMenu("Наличные")
        screen.frames()
        choose("Расход")
        choose("Долг")
        val expected = listOf<OperationDetails>(OperationDetails.Expense(cash, 500, null, null))

        // Do
        choose("Расход")
        screen.press(Key.Enter)
        val actual = added()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the form is asked again EXPECT what is typed kept without a question`() {
        // Prepare
        show()
        ask()
        screen.press(Key.Seven)
        screen.press(Key.Seven)
        val expected = Triple(false, true, 0)

        // Do
        ask()
        val actual = Triple(screen.guard.asking, screen.has("77"), added().size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the debt is asked over again EXPECT the debt kept without a question`() {
        // Prepare
        show()
        ask()
        choose("Долг")
        screen.type("1500")
        val expected = false to true

        // Do
        ask()
        val actual = screen.guard.asking to screen.has("1500")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a typed form is closed EXPECT the question and nothing lost after staying`() {
        // Prepare
        show()
        ask()
        screen.press(Key.Seven)
        screen.press(Key.Seven)
        val expected = Triple(true, true, true)

        // Do
        screen.click("Закрыть")
        screen.frames()
        val asked = screen.guard.asking
        screen.click("Остаться")
        screen.frames()
        val actual = Triple(asked, screen.has(FORM), screen.has("77"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only the debt is looked at EXPECT it closed without a question`() {
        // Prepare
        show()
        ask()
        choose("Долг")
        val expected = false to false

        // Do
        screen.click("Закрыть")
        screen.frames(60)
        val actual = screen.guard.asking to screen.has(FORM)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the form is asked over the open line EXPECT the line back by N with what was typed`() {
        // Prepare
        show()
        screen.press(Key.N)
        screen.type("Чай")
        val expected = Triple(null, true, "Чай")

        // Do
        ask()
        val hidden = screen.field(PAYEE)
        val form = screen.has(FORM)
        screen.click("Закрыть")
        screen.frames()
        screen.press(Key.N)
        val actual = Triple(hidden, form, screen.field(PAYEE))

        // Check
        assertEquals<Triple<String?, Boolean, String?>>(expected, actual)
    }

    @Test
    fun `WHEN a row is clicked right before on a compact window EXPECT the form and not its card`() {
        // Prepare
        show(1000)
        screen.clickAtOnce(screen.cell("first", "Счёт"))
        val expected = true to null

        // Do
        ask()
        val actual = screen.has(FORM) to screen.cardComment()

        // Check
        assertEquals<Pair<Boolean, String?>>(expected, actual)
    }

    private fun name(text: String) {
        screen.click(if (screen.has("Как зовут")) "Как зовут" else "Имя")
        screen.frames()
        screen.type(text)
    }

    /** «Долг…» of the entry line with 1500, and another amount typed in the form. */
    private fun debtFromLine() {
        screen.press(Key.N)
        screen.press(Key.Enter)
        screen.type("1500")
        screen.click("Тип операции: Расход")
        screen.frames()
        screen.clickInMenu("Долг…")
        screen.frames(60)
        screen.click("1500")
        screen.frames()
        screen.type("700")
    }

    @Test
    fun `WHEN the window narrows over a debt from the line EXPECT what was typed over it kept`() {
        // Prepare
        show()
        debtFromLine()
        val expected = true to false

        // Do
        screen.resize(700)
        screen.frames(60)
        screen.resize(1440)
        screen.frames(60)
        val actual = screen.has("700") to screen.has("1500")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the window narrows over the debt EXPECT the debt with its amount kept`() {
        // Prepare
        show()
        ask()
        choose("Долг")
        screen.type("1500")
        val expected = true to true

        // Do
        screen.resize(700)
        screen.frames(60)
        screen.resize(1440)
        screen.frames(60)
        val actual = screen.has("Что происходит") to screen.has("1500")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the amount is stopped at a sign EXPECT what is before it on the way back`() {
        // Prepare
        show()
        ask()
        screen.press(Key.Seven)
        choose("Долг")
        screen.type("1500+")
        val expected = listOf<OperationDetails>(OperationDetails.Expense(card, 150_000, null, null))

        // Do
        choose("Расход")
        screen.press(Key.Enter)
        val actual = added()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the amount cannot be read EXPECT the debt stays with it`() {
        // Prepare
        show()
        ask()
        choose("Долг")
        screen.type("12..5")
        val expected = true to true

        // Do
        choose("Расход")
        val actual = screen.has("Что происходит") to screen.has("12..5")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only a name is typed in the debt EXPECT the question over the expense and an empty debt after it`() {
        // Prepare
        show()
        ask()
        choose("Долг")
        name("Ашот")
        choose("Расход")
        val expected = Triple(true, false, false)

        // Do
        screen.click("Закрыть")
        screen.frames()
        val asked = screen.guard.asking
        screen.guard.discard()
        screen.frames(60)
        val closed = screen.has(FORM)
        ask()
        choose("Долг")
        val actual = Triple(asked, closed, screen.has("Ашот"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the section is left without saving EXPECT nothing of the debt in the next operation`() {
        // Prepare
        show()
        ask()
        choose("Долг")
        screen.type("1500")
        name("Ашот")
        val expected = Triple(true, false, false)

        // Do
        screen.guard.leave { screen.leave() }
        screen.guard.discard()
        screen.comeBack()
        ask()
        val expense = screen.has("Сумма расхода")
        choose("Долг")
        val actual = Triple(expense, screen.has("Ашот"), screen.has("1500"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the debt is chosen while the expense is being written EXPECT one operation`() {
        // Prepare
        show()
        ask()
        screen.press(Key.Seven)
        val gate = CompletableDeferred<Unit>()
        stand.writeGate = gate
        val expected = Triple(false, 1, false)

        // Do
        screen.press(Key.Enter)
        choose("Долг")
        val debt = screen.has("Что происходит")
        gate.complete(Unit)
        screen.frames(60)
        val actual = Triple(debt, added().size, screen.has(FORM))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new operation is asked while one is being written EXPECT an empty form after it`() {
        // Prepare
        show()
        ask()
        screen.press(Key.Seven)
        val gate = CompletableDeferred<Unit>()
        stand.writeGate = gate
        val expected = listOf(700L, 7_700L)

        // Do
        screen.press(Key.Enter)
        ask()
        gate.complete(Unit)
        screen.frames(60)
        screen.press(Key.Seven)
        screen.press(Key.Seven)
        screen.press(Key.Enter)
        screen.frames(60)
        val actual = added().map { (it as OperationDetails.Expense).amountMinor }.sorted()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN digits follow the choice of the debt at once EXPECT none of them passed to the shell`() {
        // Prepare
        show()
        ask()
        val expected = emptyList<MtShortcut>()

        // Do
        screen.clickAtOnce(screen.bounds("Долг").center)
        screen.down(Key.Five)
        screen.frames(1)
        screen.down(Key.Five)
        screen.frames(60)
        val actual = screen.passed.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the section is left from an empty debt EXPECT the next operation an expense`() {
        // Prepare
        show()
        ask()
        choose("Долг")
        val expected = false to true

        // Do
        screen.leave()
        screen.comeBack()
        ask()
        val actual = screen.has("Что происходит") to screen.has("Сумма расхода")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a debt has no comment EXPECT none written`() {
        // Prepare
        show()
        ask()
        screen.press(Key.Seven)
        choose("Долг")
        name("Ашот")
        val expected = listOf<String?>(null)

        // Do
        screen.click("Сохранить")
        screen.frames(60)
        val actual = stand.all().filter { it.details is OperationDetails.Debt }.map { it.comment }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the category is chosen and taken off between two looks at the debt EXPECT the debt without it`() {
        // Prepare
        show()
        ask()
        screen.press(Key.Seven)
        val tile = screen.cardLine("Кафе")
        screen.click(tile)
        choose("Долг")
        val expected = 1 to 0
        fun shown() = screen.texts().dropWhile { it != "Из какого конверта" }.count { it == "Кафе" }
        val given = shown()

        // Do
        choose("Расход")
        screen.click(screen.cardLine("Кафе"))
        choose("Долг")
        val actual = given to shown()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the form opens on a wide window EXPECT buttons in place of the keypad, and the keypad under a finger`() {
        // Prepare
        val expected = listOf(true to false, false to true)

        // Do
        val actual = listOf(false, true).map { touch ->
            show(touch = touch)
            ask()
            val shown = screen.has("Отмена") to screen.has("00")
            screen.close()
            shown
        }
        show()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter follows a click on the account and the category EXPECT the operation with both`() {
        // Prepare
        show()
        ask()
        screen.press(Key.Seven)
        val category = (stand.all().single().details as OperationDetails.Expense).categoryId
        val expected = listOf<OperationDetails>(OperationDetails.Expense(cash, 700, category, null))

        // Do
        screen.click("Наличные")
        screen.click(screen.cardLine("Кафе"))
        screen.press(Key.Enter)
        val actual = added()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation is edited EXPECT the digit in its amount and one change by Enter`() {
        // Prepare
        show()
        val id = stand.all().single().id
        screen.close()
        screen = TableScreen(stand, 1440, start = FeedDetail.Edit(id))
        screen.frames(60)
        val expected = Triple(false, 1, 1_000_700L)

        // Do
        val keypad = screen.has("00")
        screen.press(Key.Seven)
        screen.press(Key.Enter)
        val actual = Triple(keypad, stand.all().size, (stand.all().single().details as OperationDetails.Expense).amountMinor)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saving is refused EXPECT the digits after it in the amount`() {
        // Prepare
        show()
        ask()
        val expected = listOf<OperationDetails>(OperationDetails.Expense(card, 700, null, null))

        // Do
        screen.click("Сохранить")
        screen.press(Key.Seven)
        screen.press(Key.Enter)
        val actual = added()

        // Check
        assertEquals(expected, actual)
    }
}
