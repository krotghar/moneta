package app.moneta.feature.operations.table.line

import androidx.compose.ui.input.key.Key
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.feature.operations.feed.FeedDetail
import app.moneta.feature.operations.feed.FeedRequests
import app.moneta.feature.operations.table.TableScreen
import app.moneta.feature.operations.table.TableStand
import app.moneta.feature.operations.table.december
import kotlinx.coroutines.flow.first
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val PAYEE = "Кому или от кого"
private const val AMOUNT = "Сумма"
private const val KIND = "Тип операции"
private const val DATE = "Дата"

class EntryLineScreenTest {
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
    fun `WHEN a new operation is asked by the shell EXPECT the cursor in the line`() {
        // Prepare
        seed()
        show()
        val expected = "" to false

        // Do
        stand.koin.get<FeedRequests>().newOperation()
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
        screen.guard.leave { stand.koin.get<FeedRequests>().newOperation() }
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

    private fun openDebt(payee: String) {
        screen.press(Key.N)
        screen.click("$DATE: 26.12")
        screen.frames()
        screen.type("24.12")
        screen.press(Key.Tab)
        screen.type(payee)
        screen.press(Key.Enter)
        screen.type("100+50")
        chooseKind("Долг…")
        screen.frames(60)
    }

    @Test
    fun `WHEN a debt is chosen in the line and saved EXPECT all that was typed written and the line empty`() {
        // Prepare
        val card = seed()
        stand.run { stand.account("А другой") }
        show()
        val expected = listOf<Any?>(
            Triple(december(24), card, 15_000L), DebtDirection.GIVEN, listOf("Арам", "Кофейня"), "", false,
        )

        // Do
        openDebt("Арам")
        screen.click("Сохранить")
        screen.frames(60)
        val debt = stand.all().single { it.details is OperationDetails.Debt }
        val details = debt.details as OperationDetails.Debt
        screen.press(Key.N)
        val actual = listOf(Triple(debt.date, details.accountId, details.amountMinor), details.direction, names(), screen.field(PAYEE), screen.has("$AMOUNT: 100+50"))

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
        screen.guard.leave { stand.koin.get<FeedRequests>().newOperation() }
        screen.frames()
        screen.click("Сохранить")
        screen.frames(60)
        val actual = Triple(added().size, screen.field(PAYEE), screen.has("$AMOUNT: 100+50"))

        // Check
        assertEquals<Triple<Int, String?, Boolean>>(expected, actual)
    }
}
