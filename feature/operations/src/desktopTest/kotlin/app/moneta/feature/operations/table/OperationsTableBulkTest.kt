package app.moneta.feature.operations.table

import androidx.compose.ui.input.key.Key
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import app.moneta.feature.operations.feed.FeedRequests
import app.moneta.testing.SwingThreadRule
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val ACCOUNT = "Счёт"
private const val MENU = "Категория: начните печатать"

/** Actions on the marked rows of the table, on the screen. */
class OperationsTableBulkTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val stand = TableStand()
    private var screen: TableScreen? = null

    @AfterTest
    fun tearDown() {
        screen?.close()
        stand.close()
    }

    private fun show(width: Int = 1440): TableScreen = TableScreen(stand, width).also { screen = it }

    private class Seed(val card: AccountId, val food: CategoryId, val ids: List<OperationId>)

    /** Newest first: «кофе», «чай», «сок». */
    private fun seed(): Seed = stand.run {
        stand.startBudget()
        val card = stand.account("Карта")
        val food = stand.category("Еда")
        val ids = listOf("кофе", "чай", "сок").mapIndexed { index, comment ->
            stand.add(december(20 - index), OperationDetails.Expense(card, 100_000L * (index + 1), null, null), comment)
        }
        Seed(card, food, ids)
    }

    private fun categories(ids: List<OperationId>): List<CategoryId?> = ids.map { stand.stored(it)?.details?.categoryId() }

    private fun left(): Set<String?> = stand.all().mapTo(mutableSetOf()) { it.comment }

    private fun TableScreen.mark(vararg comments: String) = comments.forEach { click(cell(it, ACCOUNT), meta = true) }

    @Test
    fun `WHEN the section is left and opened again EXPECT the rows still marked`() {
        // Prepare
        seed()
        val screen = show()
        screen.mark("кофе", "сок")
        val expected = 2

        // Do
        screen.leave()
        screen.comeBack()
        val actual = screen.markedRows()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sort out is left for long and opened again EXPECT the rows still marked`() {
        // Prepare
        seed()
        val screen = show()
        screen.click("Разнести 3")
        screen.mark("кофе", "сок")
        val expected = 2

        // Do
        screen.leave()
        stand.dispatcher.scheduler.advanceTimeBy(60_000)
        screen.frames()
        screen.comeBack()
        val actual = screen.markedRows()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the window gets narrow and wide again EXPECT the rows still marked`() {
        // Prepare
        seed()
        val screen = show()
        screen.mark("кофе", "сок")
        val expected = 2

        // Do
        screen.resize(800)
        screen.resize(1440)
        val actual = screen.markedRows()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN marked rows are searched away and Delete pressed EXPECT nothing deleted and no marks left`() {
        // Prepare
        seed()
        val screen = show()
        screen.mark("кофе", "сок")
        screen.click("Получатель, комментарий, сумма")
        screen.type("нет такого")
        screen.press(Key.Delete)
        val expected = setOf("кофе", "чай", "сок") to 0

        // Do
        screen.type("")
        val actual = left() to screen.markedRows()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the table is emptied by a filter and filled again EXPECT no marks left`() {
        // Prepare
        seed()
        val screen = show()
        screen.mark("кофе", "сок")
        screen.click("Ждут «Провести» 0")
        val expected = 0

        // Do
        screen.click("Ждут «Провести» 0")
        val actual = screen.markedRows()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN search narrows the marked rows EXPECT Delete to take the shown ones only`() {
        // Prepare
        seed()
        val screen = show()
        screen.mark("кофе", "сок")
        screen.click("Получатель, комментарий, сумма")
        screen.type("сок")
        screen.press(Key.Enter)
        val expected = setOf("кофе", "чай")

        // Do
        screen.press(Key.Delete)
        val actual = left()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Delete is pressed with marks on other rows than the current one EXPECT the marked ones deleted`() {
        // Prepare
        seed()
        val screen = show()
        screen.mark("кофе", "чай")
        screen.click(screen.cell("сок", ACCOUNT))
        val expected = setOf<String?>("сок")

        // Do
        screen.press(Key.Delete)
        val actual = left()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Delete is pressed without marks EXPECT the current row alone deleted`() {
        // Prepare
        seed()
        val screen = show()
        screen.click(screen.cell("чай", ACCOUNT))
        val expected = setOf<String?>("кофе", "сок")

        // Do
        screen.press(Key.Delete)
        val actual = left()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN C is pressed with marks EXPECT the category written to the marked rows only`() {
        // Prepare
        val seed = seed()
        val screen = show()
        screen.mark("кофе", "чай")
        screen.click(screen.cell("сок", ACCOUNT))
        val expected = listOf(seed.food, seed.food, null)

        // Do
        screen.press(Key.C)
        screen.clickInMenu("Еда")
        val actual = categories(seed.ids)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a marked row leaves the list while the menu is open EXPECT it left as it was`() {
        // Prepare
        val seed = seed()
        val screen = show()
        screen.mark("кофе", "чай")
        screen.press(Key.C)
        stand.run { stand.operations.change(setOf(seed.ids[0])) { it.toInput().copy(date = LocalDate(2026, 11, 20)) } }
        screen.frames()
        val expected = listOf(null, seed.food, null)

        // Do
        screen.clickInMenu("Еда")
        val actual = categories(seed.ids)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Delete comes before the table has dropped a gone row EXPECT it left alone`() {
        // Prepare
        val seed = seed()
        val screen = show()
        screen.mark("кофе", "чай")
        stand.run { stand.operations.change(setOf(seed.ids[0])) { it.toInput().copy(date = LocalDate(2026, 11, 20)) } }
        // The rows are counted, and no frame has drawn them yet.
        repeat(20) { stand.dispatcher.scheduler.runCurrent() }
        val expected = setOf<String?>("кофе", "сок")

        // Do
        screen.down(Key.Delete)
        screen.frames()
        val actual = left()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a tag of some marked rows is clicked twice EXPECT it put on all of them and then taken off`() {
        // Prepare
        val seed = seed()
        val trip = stand.run { stand.koin.get<TagRepository>().create(TagInput("trip", false)) }
        stand.run { stand.operations.change(setOf(seed.ids[0])) { it.toInput().copy(tagIds = setOf(trip)) } }
        val screen = show()
        screen.mark("кофе", "чай")
        fun tags() = seed.ids.map { stand.stored(it)!!.tagIds }
        val expected = Triple(true, listOf(setOf(trip), setOf(trip), emptySet()), List(3) { emptySet<TagId>() })

        // Do
        screen.clickInMenu("Метка")
        val some = screen.has("у 1 из 2")
        screen.clickInMenu("trip")
        val added = tags()
        screen.clickInMenu("Метка")
        screen.clickInMenu("trip")
        val actual = Triple(some, added, tags())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN yesterday is chosen for the marked rows EXPECT their date changed alone`() {
        // Prepare
        val seed = seed()
        val screen = show()
        screen.mark("кофе", "чай")
        val expected = listOf(december(25), december(25), december(18))

        // Do
        screen.clickInMenu("Дата")
        screen.clickInMenu("Вчера")
        val actual = seed.ids.map { stand.stored(it)!!.date }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the form is open over marked rows EXPECT the bar to act on nothing`() {
        // Prepare
        val seed = seed()
        stand.run { stand.operations.markReconciled(setOf(seed.ids[2])) }
        val screen = show()
        screen.mark("кофе", "чай")
        screen.doubleClick(screen.cell("сок", "Сумма"))
        val expected = listOf(true, true, setOf("кофе", "чай", "сок"), false)

        // Do
        screen.clickInBar("Удалить")
        screen.clickInBar("Категория")
        val actual = listOf(screen.has("Изменить операцию"), screen.hasPart("Сначала закройте форму"), left(), screen.has(MENU))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Delete is pressed twice before the rows are gone EXPECT one deletion that Ctrl+Z takes back`() {
        // Prepare
        seed()
        val screen = show()
        screen.mark("кофе", "чай")
        val expected = setOf<String?>("кофе", "чай", "сок") to false

        // Do
        screen.down(Key.Delete)
        screen.up(Key.Delete)
        screen.down(Key.Delete)
        screen.up(Key.Delete)
        screen.down(Key.Z, command = true)
        screen.frames()
        val actual = left() to screen.hasPart("Ничего не удалено")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deleted rows are brought back and Delete pressed again EXPECT them deleted again`() {
        // Prepare
        seed()
        val screen = show()
        screen.mark("кофе", "чай")
        screen.press(Key.Delete)
        screen.press(Key.Z, command = true)
        screen.mark("кофе", "чай")
        val expected = setOf<String?>("сок")

        // Do
        screen.press(Key.Delete)
        val actual = left()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the only expense leaves while the menu of a mixed choice is open EXPECT the menu closed`() {
        // Prepare
        val seed = seed()
        val salary = stand.run { stand.add(december(17), OperationDetails.Income(seed.card, 900_000, null, null), "зарплата") }
        val screen = show()
        screen.mark("кофе", "зарплата")
        screen.press(Key.C)
        val expected = Triple(true, false, null)

        // Do
        val open = screen.has(MENU)
        stand.run { stand.operations.delete(seed.ids[0]) }
        screen.frames()
        val actual = Triple(open, screen.has(MENU), stand.stored(salary)!!.details.categoryId())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a few rows of one payee are marked EXPECT its usual category offered`() {
        // Prepare
        val (card, food, shop) = stand.run { Triple(stand.account("Карта"), stand.category("Еда"), stand.payee("Лавка")) }
        stand.run {
            stand.add(december(1), OperationDetails.Expense(card, 100, food, shop), "образец")
            (1..2).forEach { stand.add(december(10 + it), OperationDetails.Expense(card, 100L * it, null, shop), "лот $it") }
        }
        val screen = show()
        screen.mark("лот 1", "лот 2")
        val expected = true

        // Do
        screen.press(Key.C)
        val actual = screen.has("Как в прошлый раз")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more than fifty rows are marked EXPECT no usual category offered`() {
        // Prepare
        val (card, food, shop) = stand.run { Triple(stand.account("Карта"), stand.category("Еда"), stand.payee("Лавка")) }
        stand.run {
            stand.add(LocalDate(2026, 11, 1), OperationDetails.Expense(card, 100, food, shop), "образец")
            (1..51).forEach { stand.add(december(1 + it % 25), OperationDetails.Expense(card, 100L * it, null, shop), "лот $it") }
        }
        val screen = show()
        screen.click("Получатель, комментарий, сумма")
        screen.type("лот")
        screen.press(Key.Enter)
        screen.press(Key.A, command = true)
        val expected = true to false

        // Do
        screen.press(Key.C)
        val actual = screen.has(MENU) to screen.has("Как в прошлый раз")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a marked row is right clicked EXPECT the menu to act on all of them`() {
        // Prepare
        seed()
        val screen = show()
        screen.mark("кофе", "чай")
        screen.longPress(screen.cell("кофе", ACCOUNT))
        val expected = Triple(true, false, setOf<String?>("сок"))

        // Do
        val says = screen.has("Категория у 2…")
        val single = screen.has("Открыть форму")
        screen.clickInMenu("Удалить 2")
        val actual = Triple(says, single, left())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an envelope is asked for while the card lies over the table EXPECT the card closed`() {
        // Prepare
        val seed = seed()
        val screen = show(1000)
        screen.click(screen.cell("кофе", ACCOUNT))
        screen.frames()
        val expected = true to false

        // Do
        val open = screen.has("Закрыть")
        stand.koin.get<FeedRequests>().openCategory(seed.food, YearMonth(2026, 12))
        screen.frames()
        val actual = open to screen.has("Закрыть")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN marked rows are filtered away and their card comes back EXPECT Delete and C to act on nothing`() {
        // Prepare
        val seed = seed()
        payment(seed.card, 20, "аренда")
        val screen = show()
        screen.mark("кофе", "чай")
        screen.click("Ждут «Провести» 1")
        val expected = Triple(true, setOf<String?>("кофе", "чай", "сок"), false)

        // Do
        val shown = screen.has("Закрыть")
        screen.press(Key.Delete)
        screen.press(Key.Backspace, command = true)
        screen.press(Key.C)
        val actual = Triple(shown, left(), screen.has(MENU))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the row of the card over the table is filtered away EXPECT Delete to delete nothing`() {
        // Prepare
        val seed = seed()
        payment(seed.card, 20, "аренда")
        val screen = show(1024)
        screen.click(screen.cell("кофе", ACCOUNT))
        screen.frames()
        screen.click("Ждут 1")
        val expected = true to setOf<String?>("кофе", "чай", "сок")

        // Do
        val shown = screen.has("Закрыть")
        screen.press(Key.Delete)
        val actual = shown to left()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the month is changed or the row is searched away EXPECT Delete to delete nothing`() {
        // Prepare
        val seed = seed()
        stand.run { stand.add(LocalDate(2026, 11, 5), OperationDetails.Expense(seed.card, 100, null, null), "ноябрь") }
        val screen = show()
        screen.click(screen.cell("кофе", ACCOUNT))
        screen.clickInMenu("Предыдущий месяц")
        screen.press(Key.Delete)
        screen.clickInMenu("Следующий месяц")
        screen.click(screen.cell("чай", ACCOUNT))
        screen.click("Получатель, комментарий, сумма")
        screen.type("сок")
        screen.press(Key.Enter)
        val expected = setOf<String?>("кофе", "чай", "сок", "ноябрь")

        // Do
        screen.press(Key.Delete)
        val actual = left()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another operation of the payee is opened from the card EXPECT Delete to take it`() {
        // Prepare
        stand.run {
            val card = stand.account("Карта")
            val shop = stand.payee("Лавка")
            stand.add(december(20), OperationDetails.Expense(card, 100_000, null, shop), "декабрь")
            stand.add(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 777_700, null, shop), "ноябрь")
        }
        val screen = show()
        screen.click(screen.cell("декабрь", ACCOUNT))
        screen.click(screen.cardLine("5 ноя"))
        val expected = setOf<String?>("декабрь")

        // Do
        screen.press(Key.Delete)
        val actual = left()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a chip is clicked and keys follow without a click on the table EXPECT the shown rows sorted out`() {
        // Prepare
        val seed = seed()
        val screen = show()
        screen.click("Разнести 3")

        // Do
        screen.press(Key.A, command = true)
        screen.press(Key.C)
        screen.type("Еда")
        screen.press(Key.Enter)
        val actual = categories(seed.ids)

        // Check
        val expected = List<CategoryId?>(3) { seed.food }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a filter is chosen in the menu of a chip EXPECT the keys to act on the rows`() {
        // Prepare
        seed()
        val screen = show()
        screen.click("Тип")
        screen.clickInMenu("Расходы")
        val expected = 3

        // Do
        screen.press(Key.A, command = true)
        val actual = screen.markedRows()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the marked rows are of two currencies EXPECT the count by each account and not in the header`() {
        // Prepare
        val seed = seed()
        stand.run {
            val dollars = stand.account("Доллары", currency = CurrencyCode("USD"))
            stand.add(december(1), OperationDetails.Expense(dollars, 100, null, null), "usd")
        }
        val screen = show()
        screen.mark("кофе", "чай", "usd")
        val expected = Triple(true, true, false)

        // Do
        screen.clickInBar("Счёт")
        val actual = Triple(screen.has("2 из 3"), screen.has("1 из 3"), screen.hasPart("Изменится"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a row is clicked with Shift over the card EXPECT rows marked and no card`() {
        // Prepare
        seed()
        val screen = show(1000)
        screen.click(screen.cell("кофе", ACCOUNT), meta = true)
        val expected = 3 to false

        // Do
        screen.click(screen.cell("сок", ACCOUNT), shift = true)
        screen.frames()
        val actual = screen.markedRows() to screen.has("Закрыть")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN eleven operations are sorted out by keys and undone once EXPECT all written and all returned`() {
        // Prepare
        val (food, ids) = stand.run {
            stand.startBudget()
            val card = stand.account("Карта")
            val food = stand.category("Еда")
            stand.category("Такси")
            food to (1..11).map { stand.add(december(it), OperationDetails.Expense(card, 1_000L * it, null, null), "покупка $it") }
        }
        val screen = show()
        screen.click("Разнести 11")
        screen.click(screen.cell("покупка 11", ACCOUNT))

        // Do
        screen.press(Key.A, command = true)
        screen.press(Key.C)
        screen.type("Еда")
        screen.press(Key.Enter)
        val written = categories(ids)
        screen.press(Key.Z, command = true)
        val actual = written to categories(ids)

        // Check
        val expected = List(11) { food } to List<CategoryId?>(11) { null }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Delete follows Ctrl+A without a frame EXPECT all the shown rows deleted`() {
        // Prepare
        seed()
        val screen = show()
        screen.click(screen.cell("кофе", ACCOUNT))
        val expected = emptySet<String?>()

        // Do
        screen.down(Key.A, command = true)
        screen.down(Key.Delete)
        screen.frames()
        val actual = left()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a reconciled operation is among the deleted EXPECT the question and deletion after the answer`() {
        // Prepare
        val seed = seed()
        stand.run { stand.operations.markReconciled(setOf(seed.ids[0])) }
        val screen = show()
        screen.mark("кофе", "чай")
        screen.press(Key.Delete)
        val asked = screen.has("Удалить 2 операции? Из них 1 сверена.") to left().size

        // Do
        screen.clickInMenu("Удалить")
        val actual = asked to left()

        // Check
        val expected = (true to 3) to setOf<String?>("сок")
        assertEquals(expected, actual)
    }

    private fun payment(card: AccountId, day: Int, comment: String) = stand.run {
        stand.koin.get<RecurringOperationRepository>().create(
            RecurringOperationInput(
                OperationDetails.Expense(card, 500_000, null, null), comment, RecurrenceRule(december(day), december(day), PeriodUnit.MONTH, 1), null,
            ),
        )
    }

    @Test
    fun `WHEN marked payments are posted from the bar EXPECT the due ones posted and the rest still marked`() {
        // Prepare
        val seed = seed()
        payment(seed.card, 20, "аренда")
        payment(seed.card, 29, "связь")
        val screen = show()
        screen.mark("аренда", "связь")
        val expected = Triple(1, 1, setOf("кофе", "чай", "сок", "аренда"))

        // Do
        screen.clickInMenu("Провести")
        screen.frames()
        val handled = stand.run { stand.koin.get<RecurringOperationRepository>().observeHandled().first() }
        val actual = Triple(handled.size, screen.markedRows(), left())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the bar of the marked rows comes and the section goes EXPECT the shell told`() {
        // Prepare
        seed()
        val screen = show()
        val requests = stand.koin.get<FeedRequests>()
        val before = requests.barShown.value

        // Do
        screen.mark("кофе")
        val marked = requests.barShown.value
        screen.leave()
        val actual = listOf(before, marked, requests.barShown.value)

        // Check
        val expected = listOf(false, true, false)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN several rows are marked EXPECT the card of the selection only beside the table`() {
        // Prepare
        seed()
        val expected = true to false

        // Do
        val wide = show()
        wide.mark("кофе", "чай")
        val beside = wide.has("Выбрано 2")
        wide.close()
        val narrow = show(1100)
        narrow.mark("кофе", "чай")
        val actual = beside to narrow.has("Выбрано 2")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations of an envelope are asked for over a filtered table EXPECT all of them and only them`() {
        // Prepare
        val seed = seed()
        val cash = stand.run { stand.account("Наличные") }
        stand.run { stand.add(december(5), OperationDetails.Expense(cash, 700_000, seed.food, null), "обед") }
        val requests = stand.koin.get<FeedRequests>()
        val screen = show()
        requests.selectAccount(seed.card)
        screen.frames()
        val expected = Triple(true, null, null)

        // Do
        requests.openCategory(seed.food, YearMonth(2026, 12))
        screen.frames()
        val actual = Triple(screen.row("обед") != null, screen.row("кофе"), requests.account.value)

        // Check
        assertEquals(expected, actual)
    }
}
