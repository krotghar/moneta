package app.moneta.feature.operations.table.line

import androidx.compose.ui.input.key.Key
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.feature.operations.feed.FeedDetail
import app.moneta.feature.operations.feed.FeedRequests
import app.moneta.feature.operations.feed.NewOperation
import app.moneta.feature.operations.table.TableScreen
import app.moneta.feature.operations.table.OperationEdits
import app.moneta.feature.operations.table.TableStand
import app.moneta.feature.operations.table.december
import app.moneta.testing.SwingThreadRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val PAYEE = "Кому или от кого"
private const val AMOUNT = "Сумма"
private const val KIND = "Тип операции"
private const val DATE = "Дата"

class EntryLineScreenTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val stand = TableStand()
    private lateinit var screen: TableScreen

    @AfterTest
    fun tearDown() {
        screen.close()
        stand.close()
    }

    private fun show(width: Int = 1440, start: FeedDetail? = null, touch: Boolean = false) {
        screen = TableScreen(stand, width, start = start, touch = touch)
    }

    private fun seed(): AccountId = stand.run {
        val card = stand.account("Карта")
        stand.add(december(20), OperationDetails.Expense(card, 100_000, stand.category("Кафе"), stand.payee("Кофейня")), "first")
        card
    }

    private fun added(): List<OperationDetails> = stand.all().filter { it.comment != "first" }.map { it.details }

    private fun expenses(): List<Long> = added().map { (it as OperationDetails.Expense).amountMinor }.sorted()

    private fun names(): List<String> = stand.run { stand.koin.get<PayeeRepository>().observePayees().first().map { it.name }.sorted() }

    /** The line with everything typed and the cursor in the amount. */
    private fun typed(payee: String = "Чай", amount: String = "1500") {
        screen.press(Key.N)
        screen.type(payee)
        screen.press(Key.Enter)
        screen.type(amount)
    }

    private fun chooseKind(text: String) {
        screen.click("$KIND: Расход")
        screen.frames()
        screen.clickInMenu(text)
        screen.frames()
    }

    @Test
    fun `WHEN payee, Enter, amount, Enter are typed after N EXPECT the operation and an empty line`() {
        // Prepare
        seed()
        show()
        val expected = listOf(listOf(150_000L), listOf("Кофейня", "Чай"), "")

        // Do
        typed()
        screen.press(Key.Enter)
        val actual = listOf(expenses(), names(), screen.field(PAYEE))

        // Check
        assertEquals<List<Any?>>(expected, actual)
    }

    @Test
    fun `WHEN an operation is added over a long month EXPECT its row the first one in view`() {
        // Prepare
        val before = List(40) { "row $it" }
        stand.run {
            val card = stand.account("Карта")
            before.forEach { stand.add(december(20), OperationDetails.Expense(card, 100_000, null, null), it) }
        }
        show()
        val expected = "Чай"

        // Do
        typed()
        screen.press(Key.Enter)
        val actual = screen.firstRow(before + "Чай")

        // Check
        assertEquals(expected, actual)
    }

    private val long = List(60) { "row%02d".format(it) }

    /** Sixty operations of December, from 1 000 drams up, on a scrolled table: `true` — the first row is out of sight. */
    private fun showScrolled(): Boolean {
        stand.run {
            val card = stand.account("Карта")
            stand.add(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 100, null, null), "november")
            long.forEachIndexed { index, comment -> stand.add(december(20), OperationDetails.Expense(card, 100_000L + index, null, null), comment) }
        }
        show()
        val top = screen.firstRow(long)
        screen.wheel(12f)
        return screen.firstRow(long) != top
    }

    @Test
    fun `WHEN an operation is added over a scrolled table EXPECT its row in view and the cursor in the next line`() {
        // Prepare
        val scrolled = showScrolled()
        typed()
        val expected = listOf<Any?>(true, true, "")

        // Do
        screen.press(Key.Enter)
        val actual = listOf<Any?>(scrolled, screen.row("Чай") != null, screen.field(PAYEE))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the next line is typed at once after Enter over a scrolled table EXPECT it kept and the row in view`() {
        // Prepare
        val scrolled = showScrolled()
        typed()
        val expected = listOf<Any?>(true, true, "сок")

        // Do
        screen.down(Key.Enter)
        screen.type("1500сок")
        screen.frames()
        val actual = listOf<Any?>(scrolled, screen.row("Чай") != null, screen.field(PAYEE))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the table is sorted by amount and a small one is added EXPECT its row in view`() {
        // Prepare
        showScrolled()
        screen.click("Сумма")
        screen.frames()
        typed(amount = "1")
        val expected = true

        // Do
        screen.press(Key.Enter)
        val actual = screen.row("Чай") != null

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation is planned for tomorrow over a scrolled table EXPECT its row in view`() {
        // Prepare
        val scrolled = showScrolled()
        typed()
        screen.click(screen.fieldBox("$DATE: 26.12"))
        screen.type("27.12")
        screen.press(Key.Tab)
        screen.click(screen.fieldBox("$AMOUNT: 1500"))
        val expected = true to true

        // Do
        screen.press(Key.Enter)
        screen.frames()
        val actual = scrolled to (screen.row("Чай") != null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the form in the card adds an operation over a scrolled table EXPECT its row in view`() {
        // Prepare
        val scrolled = showScrolled()
        val card = stand.all().first().details.let { (it as OperationDetails.Expense).accountId }
        val input = OperationInput(december(26), OperationDetails.Expense(card, 5_000, null, null), "from form", emptySet())
        val expected = true to true

        // Do
        stand.run { stand.koin.get<OperationEdits>().forms.operations.create(input) }
        screen.frames()
        val actual = scrolled to (screen.row("from form") != null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN somebody else adds an operation over a scrolled table EXPECT the table where it was`() {
        // Prepare
        val scrolled = showScrolled()
        val card = stand.all().first().details.let { (it as OperationDetails.Expense).accountId }
        val expected = Triple(true, screen.firstRow(long), false)

        // Do
        stand.run { stand.add(december(26), OperationDetails.Expense(card, 5_000, null, null), "theirs") }
        screen.frames()
        val actual = Triple(scrolled, screen.firstRow(long), screen.row("theirs") != null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation to sort out is added under «Разнести» EXPECT its row in view`() {
        // Prepare
        stand.run { stand.startBudget() }
        showScrolled()
        screen.click("Разнести 61")
        screen.frames()
        val top = screen.firstRow(long)
        screen.wheel(12f)
        val scrolled = screen.firstRow(long) != top
        typed()
        val expected = true to true

        // Do
        screen.press(Key.Enter)
        val actual = scrolled to (screen.row("Чай") != null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the filter that hides an added operation is taken off EXPECT the table at its start`() {
        // Prepare
        showScrolled()
        val requests = stand.koin.get<FeedRequests>()
        val card = stand.all().first().details.let { (it as OperationDetails.Expense).accountId }
        val input = OperationInput(december(1), OperationDetails.Expense(card, 5_000, null, null), "hidden", emptySet())
        requests.selectAccount(stand.run { stand.account("Другой") })
        screen.frames()
        val expected = Triple(false, true, false)

        // Do
        stand.run { stand.koin.get<OperationEdits>().forms.operations.create(input) }
        screen.frames()
        val hidden = screen.row("hidden") != null
        requests.selectAccount(null)
        screen.frames()
        val actual = Triple(hidden, screen.firstRow(long) != null, screen.row("hidden") != null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an added operation is of another month EXPECT the table where it was`() {
        // Prepare
        val scrolled = showScrolled()
        val card = stand.all().first().details.let { (it as OperationDetails.Expense).accountId }
        val input = OperationInput(LocalDate(2026, 11, 7), OperationDetails.Expense(card, 5_000, null, null), "past", emptySet())
        val expected = Triple(true, screen.firstRow(long), false)

        // Do
        stand.run { stand.koin.get<OperationEdits>().forms.operations.create(input) }
        screen.frames()
        val actual = Triple(scrolled, screen.firstRow(long), screen.row("past") != null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter is pressed twice with no frame EXPECT one operation and the cursor in the amount`() {
        // Prepare
        seed()
        show()
        typed()
        val expected = listOf(150_000L) to ""

        // Do
        screen.down(Key.Enter)
        screen.down(Key.Enter)
        screen.frames()
        val actual = expenses() to screen.field(AMOUNT)

        // Check
        assertEquals<Pair<List<Long>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN characters follow Enter with no frame EXPECT them in the next line`() {
        // Prepare
        seed()
        show()
        typed()
        val expected = Triple(listOf(150_000L), "сок", listOf("Кофейня", "Чай"))

        // Do
        screen.down(Key.Enter)
        screen.type("1500сок")
        val actual = Triple(expenses(), screen.field(PAYEE), names())

        // Check
        assertEquals<Triple<List<Long>, String?, List<String>>>(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z follows Enter with no frame EXPECT that line taken back and the one before it kept`() {
        // Prepare
        seed()
        show()
        typed("Чай", "10")
        screen.press(Key.Enter)
        screen.type("Сок")
        screen.press(Key.Enter)
        screen.type("20")
        val expected = Triple(listOf(1_000L), listOf("Кофейня", "Чай"), "")

        // Do
        screen.down(Key.Enter)
        screen.down(Key.Z, command = true)
        screen.frames()
        val actual = Triple(expenses(), names(), screen.field(PAYEE))

        // Check
        assertEquals<Triple<List<Long>, List<String>, String?>>(expected, actual)
    }

    @Test
    fun `WHEN the payee has a usual category EXPECT it written with the line`() {
        // Prepare
        seed()
        show()
        val expected = stand.all().single().details.let { (it as OperationDetails.Expense).categoryId to it.payeeId }

        // Do
        typed("кофейня")
        screen.press(Key.Enter)
        val actual = added().single().let { (it as OperationDetails.Expense).categoryId to it.payeeId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the write fails EXPECT the line back in its fields and a message`() {
        // Prepare
        seed()
        show()
        typed()
        stand.failWrites = true
        val expected = listOf<Any?>(0, "Чай", true, true)

        // Do
        screen.press(Key.Enter)
        val actual = listOf<Any?>(added().size, screen.field(PAYEE), screen.has("$AMOUNT: 1500"), screen.hasPart("Не записано: 26.12, Чай, 1500"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the write fails with the next line begun EXPECT that one left as it is`() {
        // Prepare
        seed()
        show()
        typed()
        stand.failWrites = true
        val expected = Triple("сок", false, true)

        // Do
        screen.down(Key.Enter)
        screen.type("1500сок")
        val actual = Triple(screen.field(PAYEE), screen.has("$AMOUNT: 1500"), screen.hasPart("Не записано: 26.12, Чай, 1500"))

        // Check
        assertEquals<Triple<String?, Boolean, Boolean>>(expected, actual)
    }

    @Test
    fun `WHEN the line is closed by Esc EXPECT what is typed back with the next N`() {
        // Prepare
        seed()
        show()
        typed()
        val expected = listOf<Any?>(null, false, "Чай", true, 0)

        // Do
        screen.press(Key.Escape)
        val closed = listOf<Any?>(screen.field(AMOUNT), screen.has("$PAYEE: Чай"))
        screen.press(Key.N)
        val actual = closed + listOf(screen.field(PAYEE), screen.has("$AMOUNT: 1500"), added().size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc is pressed with the cursor in the table EXPECT the line hidden and the card kept`() {
        // Prepare
        seed()
        show()
        screen.press(Key.N)
        screen.type("Чай")
        screen.click(screen.cell("first", "Комментарий"))
        screen.frames(60)
        val expected = listOf<Any?>(true, "first", false, "first")

        // Do
        val before = listOf(screen.has("$PAYEE: Чай"), screen.cardComment())
        screen.press(Key.Escape)
        val actual = before + listOf(screen.has("$PAYEE: Чай"), screen.cardComment())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the section is left and the window made narrower EXPECT what is typed kept`() {
        // Prepare
        seed()
        show()
        typed()
        val expected = listOf<Any?>(true, "Сок")

        // Do
        screen.leave()
        screen.comeBack()
        val back = screen.has("$AMOUNT: 1500")
        screen.click("$PAYEE: Чай")
        screen.type("Сок")
        screen.resize(1000)
        val actual = listOf<Any?>(back, screen.field(PAYEE))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the amount cannot be read EXPECT the field kept, and told of when the line is closed`() {
        // Prepare
        seed()
        show()
        typed(amount = "12..5")
        val expected = Triple("12..5", 0, true)

        // Do
        screen.press(Key.Enter)
        val kept = screen.field(AMOUNT)
        screen.press(Key.Escape)
        val actual = Triple(kept, added().size, screen.hasPart("Не записано: 12..5"))

        // Check
        assertEquals<Triple<String?, Int, Boolean>>(expected, actual)
    }

    @Test
    fun `WHEN there are no operations EXPECT the line over the text and the first operation written`() {
        // Prepare
        stand.run { stand.account("Карта") }
        show()
        val expected = listOf<Any?>(true, listOf(150_000L), "")

        // Do
        typed()
        val explained = screen.has("Операций пока нет")
        screen.press(Key.Enter)
        val actual = listOf<Any?>(explained, expenses(), screen.field(PAYEE))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the line is asked by the shell EXPECT the cursor in it`() {
        // Prepare
        seed()
        show()
        val expected = "" to false

        // Do
        stand.koin.get<FeedRequests>().newOperation(NewOperation.Line)
        screen.frames(60)
        val actual = screen.field(PAYEE) to screen.has("Новая операция")

        // Check
        assertEquals<Pair<String?, Boolean>>(expected, actual)
    }

    @Test
    fun `WHEN a new operation is asked under a finger EXPECT the form`() {
        // Prepare
        seed()
        show(touch = true)
        val expected = null to true

        // Do
        screen.press(Key.N)
        val line = screen.field(PAYEE)
        stand.koin.get<FeedRequests>().newOperation()
        screen.frames(60)
        val actual = line to screen.has("Новая операция")

        // Check
        assertEquals<Pair<String?, Boolean>>(expected, actual)
    }

    @Test
    fun `WHEN N is pressed over the card on a compact window EXPECT the card closed and the cursor in the line`() {
        // Prepare
        val card = seed()
        val id = stand.run { stand.add(december(19), OperationDetails.Expense(card, 5, null, null), "second") }
        show(1000, start = FeedDetail.Operation(id))
        val expected = Triple(true, false, "")

        // Do
        val before = screen.has("Закрыть")
        screen.press(Key.N)
        screen.frames(60)
        val actual = Triple(before, screen.has("Закрыть"), screen.field(PAYEE))

        // Check
        assertEquals<Triple<Boolean, Boolean, String?>>(expected, actual)
    }

    @Test
    fun `WHEN the accounts are in different currencies EXPECT the form with what is typed and the line kept until a save`() {
        // Prepare
        seed()
        stand.run { stand.account("Доллары", currency = CurrencyCode("USD")) }
        show()
        typed()
        chooseKind("Перевод")
        val expected = listOf<Any>(true, false, 0, true, true)

        // Do
        screen.press(Key.Enter)
        screen.frames(60)
        val form = listOf(screen.has("Новая операция"), screen.has("$KIND: Перевод"), added().size)
        screen.guard.leave { stand.koin.get<FeedRequests>().newOperation(NewOperation.Line) }
        screen.guard.discard()
        screen.frames(60)
        val actual = form + listOf(screen.has("$KIND: Перевод"), screen.has("Комментарий: Чай"))

        // Check
        assertEquals<List<Any>>(expected, actual)
    }

    @Test
    fun `WHEN the line goes on in the form and is saved there EXPECT one operation and an empty line`() {
        // Prepare
        seed()
        show()
        typed("Кофейня")
        chooseKind("В форме…")
        screen.frames(60)
        val expected = listOf<Any?>(listOf(150_000L), "", false)

        // Do
        screen.click("Сохранить")
        screen.frames(60)
        screen.press(Key.N)
        val actual = listOf<Any?>(expenses(), screen.field(PAYEE), screen.has("$AMOUNT: 1500"))

        // Check
        assertEquals(expected, actual)
    }

    /** Opens the closed field that says [field] and clicks [option] in its list. */
    private fun choose(field: String, option: String) {
        screen.click(screen.fieldBox(field))
        screen.frames()
        screen.clickInMenu(option)
        screen.frames()
    }

    private fun openDebt(payee: String, more: () -> Unit = {}) {
        screen.press(Key.N)
        screen.click("$DATE: 26.12")
        screen.frames()
        screen.type("24.12")
        screen.press(Key.Tab)
        screen.type(payee)
        screen.press(Key.Enter)
        screen.type("100+50")
        more()
        chooseKind("Долг…")
        screen.frames(60)
    }

    @Test
    fun `WHEN a debt is chosen in the line and saved EXPECT all that was typed written and the line empty`() {
        // Prepare
        seed()
        val other = stand.run { stand.account("А другой") }
        show()
        val expected = listOf<Any?>(
            Triple(december(24), other, 15_000L), DebtDirection.GIVEN, "до зарплаты", listOf("Арам", "Кофейня"), "", false,
        )

        // Do
        openDebt("Арам") {
            choose("Счёт: Карта", "А другой")
            screen.click(screen.fieldBox("Комментарий"))
            screen.frames()
            screen.type("до зарплаты")
        }
        screen.click("Сохранить")
        screen.frames(60)
        val debt = stand.all().single { it.details is OperationDetails.Debt }
        val details = debt.details as OperationDetails.Debt
        screen.press(Key.N)
        val actual = listOf(Triple(debt.date, details.accountId, details.amountMinor), details.direction, debt.comment, names(), screen.field(PAYEE), screen.has("$AMOUNT: 100+50"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the debt is dropped EXPECT the line back with what was typed`() {
        // Prepare
        seed()
        show()
        openDebt("Кофейня")
        val expected = Triple(true, "Кофейня", 0)

        // Do
        screen.click("Отмена")
        screen.frames(60)
        screen.press(Key.N)
        val actual = Triple(screen.has("$AMOUNT: 100+50"), screen.field(PAYEE), added().size)

        // Check
        assertEquals<Triple<Boolean, String?, Int>>(expected, actual)
    }

    @Test
    fun `WHEN the debt is saved on the way to a new operation EXPECT it once and the line empty`() {
        // Prepare
        seed()
        show()
        openDebt("Кофейня")
        val expected = Triple(1, "", false)

        // Do
        screen.guard.leave { stand.koin.get<FeedRequests>().newOperation(NewOperation.Line) }
        screen.frames()
        screen.click("Сохранить")
        screen.frames(60)
        val actual = Triple(added().size, screen.field(PAYEE), screen.has("$AMOUNT: 100+50"))

        // Check
        assertEquals<Triple<Int, String?, Boolean>>(expected, actual)
    }

    /** Every key of the line's Enter and those after it, with no frame between. */
    private fun keysAfterEnter(width: Int, lead: () -> Unit): List<Any?> {
        show(width)
        lead()
        screen.down(Key.Enter)
        listOf(Key.N, Key.LeftBracket, Key.DirectionDown, Key.Two, Key.Delete, Key.C, Key.Enter).forEach { screen.down(it) }
        screen.up(Key.Enter)
        screen.frames(60)
        return listOf(
            screen.guard.formOpen, screen.field(PAYEE), screen.has("$PAYEE: Чай"), screen.has("Декабрь 2026"), stand.all().size, screen.passed.toList(),
        ).also { screen.close() }
    }

    private fun leadToForm() {
        typed()
        choose("Счёт: Карта", "Вклад")
        // Without the comment column the amount is next.
        if (screen.field(AMOUNT) == null) screen.click(screen.fieldBox("$AMOUNT: 1500"))
        screen.frames()
    }

    private fun leadToDebt() {
        typed()
        screen.click("$KIND: Расход")
        screen.frames()
        screen.type("Долг")
    }

    private fun goalAccount(): AccountId = stand.run {
        val deposit = stand.account("Вклад", inBudget = false)
        stand.koin.get<SavingsGoalRepository>().create(deposit, SavingsGoalInput("Отпуск", 1_000_000, null))
        deposit
    }

    @Test
    fun `WHEN keys follow the Enter that leads to a form or a debt EXPECT it open and none of them heard by the table or the shell`() {
        // Prepare
        seed()
        goalAccount()
        val one = listOf<Any?>(true, null, false, true, 1, emptyList<Any>())
        val expected = List(4) { one }

        // Do
        val actual = listOf(1440, 1000).flatMap { width -> listOf(keysAfterEnter(width, ::leadToForm), keysAfterEnter(width, ::leadToDebt)) }
        show()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the account has an open goal EXPECT the form and nothing written`() {
        // Prepare
        seed()
        goalAccount()
        show()
        leadToForm()
        val expected = Triple(true, 0, false)

        // Do
        screen.press(Key.Enter)
        screen.frames(60)
        val actual = Triple(screen.guard.formOpen, added().size, screen.has("$PAYEE: Чай"))

        // Check
        assertEquals(expected, actual)
    }

    /** Enter down, repeated until long after the form is there, up; then pressed anew. Operations after each. */
    private fun heldEnter(lead: () -> Unit): Pair<Int, Int> {
        show()
        lead()
        repeat(12) {
            screen.down(Key.Enter)
            screen.frames(10)
        }
        screen.up(Key.Enter)
        screen.frames(60)
        val held = stand.all().size
        screen.press(Key.Enter)
        screen.frames(60)
        return (held to stand.all().size).also { screen.close() }
    }

    @Test
    fun `WHEN the Enter that leads to a form or a debt is held EXPECT nothing saved until it is pressed anew`() {
        // Prepare
        seed()
        goalAccount()
        val expected = listOf(1 to 2, 2 to 3)

        // Do
        val actual = listOf(heldEnter(::leadToForm), heldEnter(::leadToDebt))
        show()

        // Check
        assertEquals(expected, actual)
    }

    /** As in a browser, where the Enter itself goes to the line and only its repeats are heard over the section. */
    @Test
    fun `WHEN the section has not heard the first Enter of a held one EXPECT the debt not saved until it is pressed anew`() {
        // Prepare
        seed()
        show()
        typed()
        screen.click("$KIND: Расход")
        screen.frames()
        val expected = 1 to 2

        // Do
        screen.clickAtOnce(screen.bounds("Долг…").center)
        repeat(3) { screen.down(Key.Enter) }
        repeat(6) {
            screen.frames(10)
            screen.down(Key.Enter)
        }
        screen.up(Key.Enter)
        screen.frames(60)
        val held = stand.all().size
        screen.press(Key.Enter)
        screen.frames(60)
        val actual = held to stand.all().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the line holds what is not written EXPECT the shell to know, with the line hidden too, until it is saved`() {
        // Prepare
        seed()
        show()
        val expected = listOf(false, true, true, true, false)
        val actual = mutableListOf<Boolean>()

        // Do
        screen.press(Key.N)
        actual += screen.guard.fieldTyped
        screen.type("Чай")
        actual += screen.guard.fieldTyped
        screen.press(Key.Enter)
        actual += screen.guard.fieldTyped
        screen.press(Key.Escape)
        screen.frames()
        actual += screen.guard.fieldTyped
        screen.press(Key.N)
        screen.press(Key.Enter)
        screen.type("1500")
        screen.press(Key.Enter)
        screen.frames()
        actual += screen.guard.fieldTyped

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the line opens and after each operation EXPECT no list of payees over the rows`() {
        // Prepare
        seed()
        show()
        val expected = listOf(PAYEE to false, PAYEE to false)

        // Do
        fun state() = (if (screen.field(PAYEE) != null) PAYEE else "") to screen.has("Кофейня")
        screen.press(Key.N)
        val opened = state()
        screen.type("Чай")
        screen.press(Key.Enter)
        screen.type("1500")
        screen.press(Key.Enter)
        val actual = listOf(opened, state())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a letter is typed, Down is pressed or the field is clicked EXPECT the list of payees`() {
        // Prepare
        seed()
        val expected = List(5) { false to true }

        // Do
        val actual = listOf(
            { screen.type("к") },
            { screen.press(Key.DirectionDown) },
            { screen.click(screen.fieldBounds(PAYEE).center) },
            {
                screen.press(Key.Tab)
                screen.click(screen.fieldBox(PAYEE))
            },
            { screen.press(PAYEE) },
        ).map { ask ->
            show()
            screen.press(Key.N)
            val before = screen.has("Кофейня")
            ask()
            screen.frames()
            (before to screen.has("Кофейня")).also { screen.close() }
        }
        show()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter or Tab leaves the payee with nothing chosen EXPECT it empty`() {
        // Prepare
        seed()
        val expected = List(4) { true }

        // Do
        val actual = listOf(listOf(Key.Enter), listOf(Key.Tab), listOf(Key.DirectionDown, Key.Enter), listOf(Key.DirectionDown, Key.Tab)).map { keys ->
            show()
            screen.press(Key.N)
            keys.forEach(screen::down)
            screen.frames()
            screen.has(PAYEE).also { screen.close() }
        }
        show()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Tab comes to the category EXPECT its list at once`() {
        // Prepare
        seed()
        show()
        screen.press(Key.N)
        val expected = true

        // Do
        screen.press(Key.Tab)
        val actual = screen.has("Кафе")

        // Check
        assertEquals(expected, actual)
    }

    /** What the field of the payee says before anything is written, and the payees after the operation is. */
    private fun payeeOf(typed: String, keys: List<Key>): Pair<Boolean, List<String>> {
        show()
        screen.press(Key.N)
        screen.type(typed)
        keys.forEach { screen.press(it) }
        val shown = screen.has("$PAYEE: Кофейня")
        screen.click(screen.fieldBox(AMOUNT))
        screen.frames()
        screen.type("5")
        screen.press(Key.Enter)
        screen.frames()
        return (shown to names()).also { screen.close() }
    }

    @Test
    fun `WHEN the name typed starts a known one EXPECT the known one in the field and no new payee unless it is chosen`() {
        // Prepare
        seed()
        val expected = listOf(
            true to listOf("Кофейня"),
            true to listOf("Кофейня"),
            false to listOf("Коф", "Кофейня"),
        )

        // Do
        val actual = listOf(payeeOf("коф", listOf(Key.Enter)), payeeOf("КОФЕЙНЯ", listOf(Key.Tab)), payeeOf("Коф", listOf(Key.DirectionDown, Key.Enter)))
        show()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the day changes under the line EXPECT its own date moved on the screen and in the operation, and after it`() {
        // Prepare
        seed()
        show()
        typed()
        val expected = listOf<Any?>(true, listOf(december(27), december(28)))

        // Do
        stand.day.value = december(27)
        screen.frames()
        val shown = screen.has("$DATE: 27.12")
        screen.press(Key.Enter)
        screen.press(Key.Escape)
        stand.day.value = december(28)
        screen.frames()
        typed("Сок", "7")
        screen.press(Key.Enter)
        val actual = listOf<Any?>(shown, stand.all().filter { it.comment != "first" }.map { it.date }.sorted())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the day changes under a chosen date EXPECT it kept for this operation and the next`() {
        // Prepare
        seed()
        show()
        screen.press(Key.N)
        screen.click(screen.fieldBox("$DATE: 26.12"))
        screen.frames()
        screen.type("24.12")
        screen.press(Key.Tab)
        screen.type("Чай")
        screen.press(Key.Enter)
        screen.type("1500")
        val expected = List(2) { december(24) }

        // Do
        stand.day.value = december(27)
        screen.frames()
        screen.press(Key.Enter)
        screen.type("Сок")
        screen.press(Key.Enter)
        screen.type("7")
        stand.day.value = december(28)
        screen.frames()
        screen.press(Key.Enter)
        val actual = stand.all().filter { it.comment != "first" }.map { it.date }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the day changes with the date field open and untouched EXPECT the new day written`() {
        // Prepare
        seed()
        show()
        typed()
        screen.click(screen.fieldBox("$DATE: 26.12"))
        screen.frames()
        val expected = listOf(december(27))

        // Do
        stand.day.value = december(27)
        screen.frames()
        screen.press(Key.Enter)
        val actual = stand.all().filter { it.comment != "first" }.map { it.date }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a category is chosen for a debt EXPECT it in the debt, and not the usual one of the payee`() {
        // Prepare
        seed()
        val food = stand.run { stand.category("Еда") }
        val expected = listOf(food, null)

        // Do
        val actual = listOf(true, false).map { chosen ->
            show()
            openDebt("Кофейня") { if (chosen) choose("Категория: Кафе", "Еда") }
            screen.click("Сохранить")
            screen.frames(60)
            screen.close()
            stand.all().filter { it.details is OperationDetails.Debt }.maxBy { it.meta.createdAt }.let { (it.details as OperationDetails.Debt).categoryId }
        }
        show()

        // Check
        assertEquals(expected, actual)
    }

    /** Enter with the write waiting at the gate, [meanwhile], then the write fails. */
    private fun failLater(meanwhile: () -> Unit) {
        seed()
        show()
        typed()
        val gate = CompletableDeferred<Unit>()
        stand.writeGate = gate
        stand.failWrites = true
        screen.press(Key.Enter)
        meanwhile()
        gate.complete(Unit)
        screen.frames()
    }

    @Test
    fun `WHEN the write fails with the line hidden EXPECT it still hidden and back with the next N`() {
        // Prepare
        failLater { screen.press(Key.Escape) }
        val expected = listOf<Any?>(false, "Чай", true)

        // Do
        val hidden = screen.has("$PAYEE: Чай")
        screen.press(Key.N)
        val actual = listOf<Any?>(hidden, screen.field(PAYEE), screen.has("$AMOUNT: 1500"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the write fails after the section is left EXPECT the line there on the way back`() {
        // Prepare
        failLater { screen.leave() }
        val expected = listOf(true, true, true)

        // Do
        screen.comeBack()
        val actual = listOf(screen.has("$PAYEE: Чай"), screen.has("$AMOUNT: 1500"), screen.hasPart("Не записано: 26.12, Чай, 1500"))

        // Check
        assertEquals(expected, actual)
    }
}
