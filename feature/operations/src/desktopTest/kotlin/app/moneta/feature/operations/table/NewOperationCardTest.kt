package app.moneta.feature.operations.table

import androidx.compose.ui.input.key.Key
import app.moneta.core.model.common.AppCalendar
import app.moneta.core.model.operation.OperationDetails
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

    private fun show(width: Int = 1440) {
        // The forms take the day from the clock of the device.
        val today = Clock.System.todayIn(AppCalendar.timeZone)
        stand.day.value = today
        val accounts = listOf(card, cash)
        stand.run {
            stand.payee("Арам")
            stand.add(today, OperationDetails.Expense(accounts.first(), 100_000, stand.category("Кафе"), null), "first")
        }
        screen = TableScreen(stand, width)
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
        val expected = listOf<Any?>("7", true, 1, 700L, false)

        // Do
        val typed = screen.texts().firstOrNull { it == "7" }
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
        val expected = Triple(false, true, 0)

        // Do
        ask()
        val actual = Triple(screen.guard.asking, screen.has("7"), added().size)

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
        val expected = Triple(true, true, true)

        // Do
        screen.click("Закрыть")
        screen.frames()
        val asked = screen.guard.asking
        screen.click("Остаться")
        screen.frames()
        val actual = Triple(asked, screen.has(FORM), screen.has("7"))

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
        screen.click("Отмена")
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
}
