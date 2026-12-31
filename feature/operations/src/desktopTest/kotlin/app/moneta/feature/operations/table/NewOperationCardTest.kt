package app.moneta.feature.operations.table

import kotlinx.coroutines.CompletableDeferred
import app.moneta.core.designsystem.component.MtShortcut
import androidx.compose.ui.input.key.Key
import app.moneta.core.model.common.AppCalendar
import app.moneta.core.model.operation.OperationDetails
import kotlinx.datetime.minus
import kotlinx.datetime.LocalDate
import kotlinx.datetime.DatePeriod
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.operation.DebtDirection
import kotlinx.coroutines.flow.first
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.account.goal.SavingsGoalId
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

    private fun show(width: Int = 1440, touch: Boolean = false, clipboard: String = "") {
        // The forms take the day from the clock of the device.
        val today = Clock.System.todayIn(AppCalendar.timeZone)
        stand.day.value = today
        val accounts = listOf(card, cash)
        stand.run {
            stand.payee("Арам")
            stand.add(today, OperationDetails.Expense(accounts.first(), 100_000, stand.category("Кафе"), null), "first")
        }
        screen = TableScreen(stand, width, touch = touch, clipboard = clipboard)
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

    private fun pick(field: String, choice: String) {
        screen.click(screen.cardLine(field))
        screen.frames()
        screen.clickInMenu(choice)
        screen.frames()
    }

    private fun comment(text: String) {
        screen.click(screen.cardLine("Комментарий"))
        screen.frames()
        screen.type(text)
    }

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
        screen.keys("1500+300")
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
        screen.keys("5")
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
        screen.keys("1500")
        val expected = false to true

        // Do
        ask()
        val actual = screen.guard.asking to screen.shows("1500")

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
    fun `WHEN a form of any kind is left after clicks inside it EXPECT the dialog and nothing written by Enter`() {
        // Prepare
        val leaves = listOf<() -> Unit>({ screen.press(Key.Escape) }, { screen.click("Закрыть") }, { screen.click(screen.cell("Кафе", "Дата")) })
        // «Отмена» stays under a dialog; a question inside the card takes its place.
        val expected = listOf("Расход", "Долг").flatMap { List(3) { listOf(true, true, true, 0) } }

        // Do
        val actual = listOf("Расход", "Долг").flatMap { kind ->
            leaves.map { leave ->
                if (::screen.isInitialized) screen.close()
                show()
                ask()
                choose(kind)
                screen.press(Key.Seven)
                screen.click(screen.cardLine("Счёт"))
                screen.frames()
                screen.press(Key.Escape)
                screen.frames()
                leave()
                screen.frames(30)
                val question = listOf(screen.guard.asking, screen.has("Не сохранять"), screen.has("Отмена"))
                screen.press(Key.Enter)
                screen.frames(30)
                val written = added().size
                screen.guard.discard()
                screen.frames()
                question + written
            }
        }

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
        screen.keys("1500")
        screen.click("Тип операции: Расход")
        screen.frames()
        screen.clickInMenu("Долг…")
        screen.frames(60)
        screen.click("Даёте в долг")
        screen.frames()
        screen.press(Key.Delete)
        screen.keys("700")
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
        val actual = screen.shows("700") to screen.shows("1500")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the window narrows over the debt EXPECT the debt with its amount kept`() {
        // Prepare
        show()
        ask()
        choose("Долг")
        screen.keys("1500")
        val expected = true to true

        // Do
        screen.resize(700)
        screen.frames(60)
        screen.resize(1440)
        screen.frames(60)
        val actual = screen.has("Даёте в долг") to screen.shows("1500")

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
        screen.press(Key.Delete)
        screen.keys("1500+")
        val expected = listOf<OperationDetails>(OperationDetails.Expense(card, 150_000, null, null))

        // Do
        choose("Расход")
        screen.press(Key.Enter)
        val actual = added()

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
        screen.keys("1500")
        name("Ашот")
        val expected = Triple(true, false, false)

        // Do
        screen.guard.leave { screen.leave() }
        screen.guard.discard()
        screen.comeBack()
        ask()
        val expense = screen.has("Сумма расхода")
        choose("Долг")
        val actual = Triple(expense, screen.has("Ашот"), screen.shows("1500"))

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
        val debt = screen.has("Даёте в долг")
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
        val actual = screen.has("Даёте в долг") to screen.has("Сумма расхода")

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
        pick("Категория", "Кафе")
        choose("Долг")
        val expected = 1 to 0
        fun shown() = screen.texts().dropWhile { it != "Из конверта" }.count { it == "Кафе" }
        val given = shown()

        // Do
        choose("Расход")
        pick("Категория", "Без категории")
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
        pick("Счёт", "Наличные")
        pick("Категория", "Кафе")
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
    fun `WHEN a comment is typed in the expense EXPECT it shown in the debt and written with it`() {
        // Prepare
        show()
        ask()
        screen.press(Key.Seven)
        comment("за обед")
        choose("Долг")
        val expected = "за обед" to listOf<String?>("за обед")

        // Do
        val shown = screen.field("Комментарий")
        name("Ашот")
        screen.click("Сохранить")
        screen.frames(60)
        val actual = shown to stand.all().filter { it.details is OperationDetails.Debt }.map { it.comment }

        // Check
        assertEquals<Pair<String?, List<String?>>>(expected, actual)
    }

    @Test
    fun `WHEN a comment is typed in the debt EXPECT it kept in the expense and in the debt again`() {
        // Prepare
        show()
        ask()
        choose("Долг")
        comment("до зарплаты")
        val expected = listOf<String?>("до зарплаты", "до зарплаты")

        // Do
        choose("Расход")
        val expense = screen.field("Комментарий")
        choose("Долг")
        val actual = listOf(expense, screen.field("Комментарий"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter is pressed in the comment EXPECT the operation written once`() {
        // Prepare
        show()
        ask()
        screen.press(Key.Seven)
        comment("за обед")
        val expected = listOf<String?>("за обед")

        // Do
        screen.press(Key.Enter)
        screen.frames(60)
        val actual = stand.all().filter { it.comment != "first" }.map { it.comment }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the destination of a transfer is chosen in its menu EXPECT the transfer to it written once`() {
        // Prepare
        show()
        val savings = stand.run { stand.account("Копилка") }
        ask()
        choose("Перевод")
        screen.press(Key.Seven)
        val expected = listOf<OperationDetails>(OperationDetails.Transfer(card, 700, savings, 700, null))

        // Do
        pick("Куда", "Копилка")
        screen.press(Key.Enter)
        screen.frames(60)
        val actual = added()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an income is given an expense category EXPECT the return said and written to it`() {
        // Prepare
        show()
        val category = (stand.all().single().details as OperationDetails.Expense).categoryId
        ask()
        choose("Доход")
        screen.press(Key.Seven)
        val expected = true to listOf<OperationDetails>(OperationDetails.Income(card, 700, category, null))

        // Do
        pick("Категория", "Кафе")
        val said = screen.has("Возврат — в конверт «Кафе»")
        screen.press(Key.Enter)
        screen.frames(60)
        val actual = said to added()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an edited operation gets another account in its menu EXPECT that operation changed`() {
        // Prepare
        show()
        val before = stand.all().single()
        screen.close()
        screen = TableScreen(stand, 1440, start = FeedDetail.Edit(before.id))
        screen.frames(60)
        val expected = listOf(before.id to (before.details as OperationDetails.Expense).copy(accountId = cash))

        // Do
        pick("Счёт", "Наличные")
        screen.press(Key.Enter)
        screen.frames(60)
        val actual = stand.all().map { it.id to it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another goal is chosen for a transfer EXPECT the money put into it`() {
        // Prepare
        show()
        val goals = stand.koin.get<SavingsGoalRepository>()
        val (savings, second) = stand.run {
            val savings = stand.account("Копилка", inBudget = false)
            goals.create(savings, SavingsGoalInput("Отпуск", 5_000_000, null))
            savings to goals.create(savings, SavingsGoalInput("Ремонт", 5_000_000, null))
        }
        ask()
        choose("Перевод")
        screen.press(Key.Seven)
        pick("Куда", "Копилка")
        val expected = listOf(OperationDetails.Transfer(card, 700, savings, 700, null)) to listOf(second)

        // Do
        screen.click(screen.texts().first { it.startsWith("Ремонт") })
        screen.frames()
        screen.press(Key.Enter)
        screen.frames(60)
        val actual = added() to stand.run { goals.observeMoves().first().map { it.goalId } }

        // Check
        assertEquals<Pair<List<OperationDetails>, List<SavingsGoalId>>>(expected, actual)
    }

    @Test
    fun `WHEN the date field is clicked EXPECT the calendar`() {
        // Prepare
        show()
        ask()
        val expected = false to true

        // Do
        val before = screen.has("Выберите дату")
        screen.click(screen.cardLine("Дата"))
        screen.frames(60)
        val actual = before to screen.has("Выберите дату")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a planned payment is posted from the form with the new amount kept EXPECT both written`() {
        // Prepare
        show()
        val rules = stand.koin.get<RecurringOperationRepository>()
        val date = stand.day.value
        val details = OperationDetails.Expense(card, 900, null, null)
        val id = stand.run { rules.create(RecurringOperationInput(details, null, RecurrenceRule(date, null, PeriodUnit.MONTH, 1, monthDay = date.day))) }
        screen.close()
        screen = TableScreen(stand, 1440, start = FeedDetail.Post(OccurrenceKey(id, date), false))
        screen.frames(60)
        val expected = listOf<OperationDetails>(details.copy(amountMinor = 9_700), details.copy(amountMinor = 9_700))

        // Do
        screen.press(Key.Seven)
        screen.frames()
        screen.click("Новая сумма для следующих")
        screen.frames()
        screen.press(Key.Enter)
        screen.frames(60)
        val actual = added() + stand.run { rules.observeRecurringOperations().first().single().details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the debt is looked at and left EXPECT the amount, account, date and comment of the expense kept`() {
        // Prepare
        show()
        ask()
        screen.press(Key.Seven)
        pick("Счёт", "Наличные")
        screen.click(screen.cardLine("Дата"))
        screen.frames(60)
        screen.click(screen.texts().first { it.startsWith("Перейти к предыдущ") })
        screen.frames(60)
        screen.click(screen.texts().first { ", 5 " in it })
        screen.frames()
        screen.click("Готово")
        screen.frames(60)
        comment("за обед")
        val date = stand.day.value.minus(DatePeriod(months = 1)).let { LocalDate(it.year, it.month, 5) }
        val expected = listOf(Triple(date, OperationDetails.Expense(cash, 700, null, null) as OperationDetails, "за обед" as String?))

        // Do
        choose("Долг")
        choose("Расход")
        screen.click("Сохранить")
        screen.frames(60)
        val actual = stand.all().filter { it.comment != "first" }.map { Triple(it.date, it.details, it.comment) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only the comment of a debt is edited EXPECT the rest of it kept`() {
        // Prepare
        show()
        val person = stand.run { stand.payee("Гор") }
        val day = stand.day.value
        val details = OperationDetails.Debt(cash, 12_345, DebtDirection.GIVEN, person)
        val id = stand.run { stand.add(day, details) }
        screen.close()
        screen = TableScreen(stand, 1440, start = FeedDetail.Edit(id))
        screen.frames(60)
        val expected = Triple(day, details as OperationDetails, "до зарплаты" as String?)

        // Do
        comment("до зарплаты")
        screen.press(Key.Enter)
        screen.frames(60)
        val actual = checkNotNull(stand.stored(id)).let { Triple(it.date, it.details, it.comment) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new person is named from the menu of a debt EXPECT one person and one debt`() {
        // Prepare
        show()
        ask()
        choose("Долг")
        screen.keys("500")
        pick("Человек", "Новый человек")
        // At once, without a click: the menu gives the focus to the name.
        screen.type("Ашот")
        val expected = listOf("Ашот") to 1

        // Do
        screen.press(Key.Enter)
        screen.press(Key.Enter)
        screen.frames(60)
        val people = stand.run { stand.koin.get<PayeeRepository>().observePayees().first() }.map { it.name }.filter { it == "Ашот" }
        val actual = people to added().count { it is OperationDetails.Debt }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new person is named in the edit of a debt EXPECT the person created once and written to it`() {
        // Prepare
        show()
        val person = stand.run { stand.payee("Гор") }
        val details = OperationDetails.Debt(cash, 500, DebtDirection.GIVEN, person)
        val id = stand.run { stand.add(stand.day.value, details) }
        screen.close()
        screen = TableScreen(stand, 1440, start = FeedDetail.Edit(id))
        screen.frames(60)
        pick("Человек", "Новый человек")
        name("Ашот")

        // Do
        screen.press(Key.Enter)
        screen.frames(60)
        val made = stand.run { stand.koin.get<PayeeRepository>().observePayees().first() }.single { it.name == "Ашот" }
        val actual = checkNotNull(stand.stored(id)).details

        // Check
        assertEquals<OperationDetails?>(details.copy(counterpartyId = made.id), actual)
    }

    @Test
    fun `WHEN an amount is pasted into the expense EXPECT it written`() {
        // Prepare
        show(clipboard = "13\u2006200,50 ֏")
        ask()
        val expected = listOf<OperationDetails>(OperationDetails.Expense(card, 1_320_050, null, null))

        // Do
        screen.pasteClipboard()
        screen.press(Key.Enter)
        screen.frames(60)
        val actual = added()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN something that is no amount is pasted EXPECT the typed one kept`() {
        // Prepare
        show(clipboard = "обед 2 шт.")
        ask()
        screen.press(Key.Seven)
        val expected = listOf<OperationDetails>(OperationDetails.Expense(card, 700, null, null))

        // Do
        screen.pasteClipboard()
        screen.press(Key.Enter)
        screen.frames(60)
        val actual = added()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an amount is pasted into the debt EXPECT it written`() {
        // Prepare
        show(clipboard = "13 200,50 ֏")
        ask()
        choose("Долг")
        val expected = listOf(1_320_050L)

        // Do
        screen.pasteClipboard()
        name("Ашот")
        screen.click("Сохранить")
        screen.frames(60)
        val actual = added().filterIsInstance<OperationDetails.Debt>().map { it.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    /** Whether the step of an edit made before the form is taken back by Ctrl+Z, pressed after [act]. */
    private fun undoneAfter(act: () -> Unit): Boolean {
        var undone = false
        stand.undo.record("Раньше") { undone = true }
        act()
        screen.press(Key.Z, command = true)
        screen.frames(60)
        return undone
    }

    @Test
    fun `WHEN Ctrl Z is pressed over a typed form of any kind EXPECT the edit before it kept`() {
        // Prepare
        show()
        ask()
        val expected = listOf(true, false, false, false)

        // Do
        val actual = listOf(
            undoneAfter {},
            undoneAfter { screen.press(Key.Seven) },
            undoneAfter { choose("Перевод") },
            undoneAfter { choose("Долг") },
        )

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
