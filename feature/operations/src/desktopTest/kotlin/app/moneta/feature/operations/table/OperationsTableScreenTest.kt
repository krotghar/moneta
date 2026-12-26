package app.moneta.feature.operations.table

import androidx.compose.ui.input.key.Key
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.feature.operations.feed.FeedDetail
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class OperationsTableScreenTest {
    private val stand = TableStand()
    private var screen: TableScreen? = null

    @AfterTest
    fun tearDown() {
        screen?.close()
        stand.close()
    }

    private fun show(width: Int, start: FeedDetail? = null): TableScreen = TableScreen(stand, width, start = start).also {
        screen?.close()
        screen = it
    }

    private fun seed() = stand.run {
        val card = stand.account("Карта")
        stand.add(december(20), OperationDetails.Expense(card, 150_000, null, null), "кофе")
        stand.add(december(19), OperationDetails.Expense(card, 250_000, null, null), "чай")
    }

    @Test
    fun `WHEN window is compact and arrows move EXPECT the card stays closed until a click`() {
        // Prepare
        seed()
        val screen = show(1000)
        screen.click(screen.cell("кофе", "Счёт"))
        screen.press(Key.Escape)
        val expected = listOf(false, true)

        // Do
        screen.press(Key.DirectionDown)
        val moved = screen.has("Закрыть")
        screen.click(screen.cell("чай", "Счёт"))
        screen.frames()
        val actual = listOf(moved, screen.has("Закрыть"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN window is 900, 1100, 1280 and 1440 wide EXPECT the comment column only on 1100 and 1440`() {
        // Prepare
        seed()
        val expected = listOf(false, true, false, true)

        // Do
        val actual = listOf(900, 1100, 1280, 1440).map { show(it).has("Комментарий") }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN row is long pressed EXPECT its menu`() {
        // Prepare
        seed()
        val screen = show(1100)
        val expected = false to true

        // Do
        val before = screen.has("Открыть форму")
        screen.longPress(screen.cell("кофе", "Счёт"))
        val actual = before to screen.has("Открыть форму")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Cmd click marks a row EXPECT the mark dropped`() {
        // Prepare
        seed()
        val screen = show(1440)
        val expected = 0

        // Do
        screen.click(screen.cell("кофе", "Счёт"), meta = true)
        val actual = screen.markedRows()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence of this month is posted from the menu EXPECT one operation of today and nothing waiting`() {
        // Prepare
        stand.run {
            val card = stand.account("Карта")
            stand.koin.get<RecurringOperationRepository>().create(
                RecurringOperationInput(
                    OperationDetails.Expense(card, 500_000, null, null), "аренда", RecurrenceRule(december(20), december(20), PeriodUnit.MONTH, 1), null,
                ),
            )
        }
        val screen = show(1440)
        val expected = "ждёт с 20 дек" to "26 декабря, Без получателя, Без категории, Карта, аренда, −5"

        // Do
        val before = screen.row("аренда").orEmpty().substringAfter("Карта, ").substringBefore(",")
        screen.longPress(screen.cell("аренда", "Счёт"))
        screen.clickInMenu("Провести")
        val actual = before to screen.row("аренда").orEmpty().take(expected.second.length)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN overdue occurrence of a past month is posted by the plan EXPECT the operation in that month`() {
        // Prepare
        val november = LocalDate(2026, 11, 28)
        stand.run {
            val card = stand.account("Карта")
            stand.koin.get<RecurringOperationRepository>().create(
                RecurringOperationInput(
                    OperationDetails.Expense(card, 500_000, null, null), "аренда", RecurrenceRule(november, november, PeriodUnit.MONTH, 1), null,
                ),
            )
        }
        val screen = show(1440)
        screen.longPress(screen.cell("аренда", "Счёт"))
        screen.clickInMenu("Провести")
        val expected = Triple(true, null, november)

        // Do
        val asked = screen.has("Сегодня, 26 декабря")
        screen.click("По плану, 28 ноября")
        val stored = stand.all().single()
        val actual = Triple(asked, screen.row("аренда"), stored.date)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN post and skip are clicked twice EXPECT one step for each`() {
        // Prepare
        stand.run {
            val card = stand.account("Карта")
            stand.add(december(1), OperationDetails.Expense(card, 100, null, null), "marker")
            listOf("аренда", "бассейн").forEach { name ->
                stand.koin.get<RecurringOperationRepository>().create(
                    RecurringOperationInput(
                        OperationDetails.Expense(card, 500_000, null, null), name, RecurrenceRule(december(20), december(20), PeriodUnit.MONTH, 1), null,
                    ),
                )
            }
        }
        val screen = show(1440)
        val expected = listOf(2, 1, 0)

        // Do
        screen.click(screen.cell("аренда", "Счёт"))
        val post = screen.bounds("Провести").center
        screen.clickAtOnce(post)
        screen.clickAtOnce(post)
        screen.frames()
        screen.click(screen.cell("бассейн", "Счёт"))
        val skip = screen.bounds("Пропустить").center
        screen.clickAtOnce(skip)
        screen.clickAtOnce(skip)
        screen.frames()
        fun waiting() = listOf("аренда", "бассейн").count { screen.row(it).orEmpty().contains("ждёт") }
        val done = stand.all().size
        stand.run { stand.undo.undoLast() }
        screen.frames()
        val skipUndone = waiting()
        stand.run { stand.undo.undoLast() }
        screen.frames()
        val actual = listOf(done, skipUndone, 2 - waiting())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the second click on post lands on the card of the operation EXPECT nothing pressed there`() {
        // Prepare
        stand.run {
            stand.koin.get<RecurringOperationRepository>().create(
                RecurringOperationInput(
                    OperationDetails.Expense(stand.account("Карта"), 500_000, null, null), "аренда",
                    RecurrenceRule(december(20), december(20), PeriodUnit.MONTH, 1), null,
                ),
            )
        }
        val screen = show(1440)
        screen.click(screen.cell("аренда", "Счёт"))
        screen.clickAtOnce(screen.bounds("Провести").center)
        screen.frames(6)
        val expected = Triple(true, false, true)

        // Do
        val replaced = screen.has("Удалить операцию")
        screen.click("Ещё действия")
        val early = screen.has("Открыть форму")
        screen.frames(20)
        screen.click("Ещё действия")
        val actual = Triple(replaced, early, screen.has("Открыть форму"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the summary leads to the uncategorized EXPECT the view on however often it is clicked`() {
        // Prepare
        stand.run {
            stand.startBudget()
            stand.add(december(20), OperationDetails.Expense(stand.account("Карта"), 100, null, null), "кофе")
        }
        val screen = show(1440)
        val expected = listOf("Всё время", "Всё время")

        // Do
        val actual = List(2) {
            screen.click(screen.cardLine("Без категории"))
            screen.frames()
            screen.texts().first { it == "Всё время" || it == "Декабрь 2026" }
        }

        // Check
        assertEquals(expected, actual)
    }
}
