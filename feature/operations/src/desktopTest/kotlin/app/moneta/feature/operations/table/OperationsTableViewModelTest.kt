package app.moneta.feature.operations.table

import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.repository.OperationRepository
import app.moneta.feature.operations.feed.FeedRequests
import app.moneta.feature.operations.table.logic.FieldEdit
import app.moneta.feature.operations.table.logic.TableView
import app.moneta.feature.operations.table.logic.with
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val december = YearMonth(2026, 12)

class OperationsTableViewModelTest {
    private val stand = TableStand()
    private val requests = stand.koin.get<FeedRequests>()
    private val watching = mutableListOf<Job>()

    @AfterTest
    fun tearDown() {
        watching.forEach { it.cancel() }
        stand.close()
    }

    private fun open(): OperationsTableViewModel {
        val model = stand.koin.get<OperationsTableViewModel>()
        watching += CoroutineScope(stand.dispatcher).launch { model.state.collect {} }
        settle()
        return model
    }

    private fun settle() = stand.dispatcher.scheduler.runCurrent()

    private val OperationsTableViewModel.content get() = state.value as TableUiState.Content

    private val OperationsTableViewModel.comments get() = content.rows.map { it.comment }

    @Test
    fun `WHEN table is opened EXPECT the current month`() {
        // Prepare
        stand.run {
            val card = stand.account("Карта")
            stand.add(december(3), OperationDetails.Expense(card, 100, null, null), "dec")
            stand.add(LocalDate(2026, 11, 3), OperationDetails.Expense(card, 100, null, null), "nov")
        }
        val expected = december to listOf("dec")

        // Do
        val model = open()
        val actual = model.content.filter.month to model.comments

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN search is typed EXPECT all time and the month back after clearing`() {
        // Prepare
        stand.run {
            val card = stand.account("Карта")
            stand.add(december(3), OperationDetails.Expense(card, 100, null, null), "чай дома")
            stand.add(LocalDate(2026, 11, 3), OperationDetails.Expense(card, 100, null, null), "чай")
            stand.add(december(4), OperationDetails.Expense(card, 100, null, null), "кофе")
        }
        val model = open()
        val expected = listOf(true to listOf("чай дома", "чай"), false to listOf("кофе", "чай дома"))

        // Do
        val actual = listOf("чай", "").map { text ->
            model.type(text)
            settle()
            model.content.filter.allTime to model.comments
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN months are stepped EXPECT them kept between the first operation and the horizon and back from all time`() {
        // Prepare
        stand.run {
            val card = stand.account("Карта")
            stand.add(LocalDate(2026, 11, 3), OperationDetails.Expense(card, 100, null, null))
        }
        val model = open()
        val november = YearMonth(2026, 11)
        val expected = listOf(november, november, null, november)

        // Do
        val actual = listOf({ model.step(-1) }, { model.step(-1) }, { model.setMonth(null) }, { model.step(1) }).map { act ->
            act()
            settle()
            model.content.filter.month
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account is chosen in the side panel EXPECT the table filtered and the chip set`() {
        // Prepare
        val cash = stand.run {
            val card = stand.account("Карта")
            val cash = stand.account("Наличные")
            stand.add(december(3), OperationDetails.Expense(card, 100, null, null), "card")
            stand.add(december(4), OperationDetails.Transfer(card, 100, cash, 100, null), "to cash")
            cash
        }
        val model = open()
        val expected = cash to listOf("to cash")

        // Do
        requests.toggleAccount(cash)
        settle()
        val actual = model.content.filter.accountId to model.comments

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reset is pressed EXPECT the panel account cleared too and the month kept`() {
        // Prepare
        val cash = stand.run {
            val card = stand.account("Карта")
            stand.add(LocalDate(2026, 11, 3), OperationDetails.Expense(card, 100, null, null), "card")
            stand.account("Наличные")
        }
        val model = open()
        model.step(-1)
        requests.selectAccount(cash)
        model.setView(TableView.Awaiting)
        settle()
        val expected = Triple(null, listOf("card"), YearMonth(2026, 11))

        // Do
        model.reset()
        settle()
        val actual = Triple(requests.account.value, model.comments, model.content.filter.month)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one operation changes EXPECT the other rows kept as the same instances`() {
        // Prepare
        val changed = stand.run {
            val card = stand.account("Карта")
            repeat(3) { stand.add(december(3 + it), OperationDetails.Expense(card, 100, null, null), "row $it") }
            stand.add(december(20), OperationDetails.Expense(card, 100, null, null), "changed")
        }
        val model = open()
        val before = model.content.rows
        val expected = listOf(false, true, true, true)

        // Do
        stand.run { stand.koin.get<OperationRepository>().change(setOf(changed)) { it.with(FieldEdit.SetComment("new")) } }
        settle()
        val actual = model.content.rows.zip(before) { now, was -> now === was }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an account is chosen EXPECT only its operations counted to sort out`() {
        // Prepare
        val card = stand.run {
            stand.startBudget()
            val card = stand.account("Карта")
            val cash = stand.account("Наличные")
            stand.add(december(3), OperationDetails.Expense(card, 100, null, null), "card")
            stand.add(december(4), OperationDetails.Expense(cash, 100, null, null), "cash")
            card
        }
        val model = open()
        val expected = listOf(2, 1) to 2

        // Do
        val all = model.content.toSortOut
        model.setAccount(card)
        settle()
        val actual = listOf(all, model.content.toSortOut) to model.content.base.counters.uncategorized

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN uncategorized view is on and the last one is sorted out EXPECT the empty state`() {
        // Prepare
        val (id, food) = stand.run {
            stand.startBudget()
            val card = stand.account("Карта")
            stand.add(december(3), OperationDetails.Expense(card, 100, null, null), "todo") to stand.category("Еда")
        }
        val model = open()
        model.setView(TableView.Uncategorized)
        settle()
        val expected = listOf(1 to listOf("todo"), 0 to emptyList())

        // Do
        val before = model.content.base.counters.uncategorized to model.comments
        stand.koin.get<OperationEdits>().apply(id, FieldEdit.SetCategory(food))
        settle()
        val actual = listOf(before, model.content.base.counters.uncategorized to model.comments)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the next month begins EXPECT the table to follow and the coming operation to stop waiting`() {
        // Prepare
        val january = LocalDate(2027, 1, 1)
        stand.run {
            val card = stand.account("Карта")
            stand.add(december(20), OperationDetails.Expense(card, 100, null, null), "december")
            stand.add(january, OperationDetails.Expense(card, 200, null, null), "january")
        }
        val model = open()
        val expected = listOf(december to listOf("december"), YearMonth(2027, 1) to listOf("january")) to false

        // Do
        val before = model.content.filter.month to model.comments
        stand.day.value = january
        settle()
        val actual = listOf(before, model.content.filter.month to model.comments) to model.content.rows.single().planned

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN transfers to a deposit and to a loan have no envelope EXPECT only the payment of the loan to sort out`() {
        // Prepare
        stand.run {
            stand.startBudget()
            val card = stand.account("Карта")
            stand.add(december(20), OperationDetails.Transfer(card, 100, stand.account("Вклад", inBudget = false), 100, null), "deposit")
            stand.add(december(19), OperationDetails.Transfer(card, 100, stand.loan("Кредит"), 100, null), "loan")
        }
        val model = open()
        val expected = listOf("Из свободных" to false, "Без категории" to true)

        // Do
        val actual = model.content.rows.map { it.category to it.uncategorized }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the summary is shown EXPECT it to follow the filter`() {
        // Prepare
        val food = stand.run {
            val card = stand.account("Карта")
            val food = stand.category("Еда")
            stand.add(december(20), OperationDetails.Expense(card, 100, food, null))
            stand.add(december(19), OperationDetails.Expense(card, 200, null, null))
            food
        }
        val model = open()
        watching += CoroutineScope(stand.dispatcher).launch { model.summary.collect {} }
        settle()
        val expected = listOf(listOf("Без категории", "Еда"), listOf("Еда"))

        // Do
        val before = model.summary.value?.top?.map { it.name }
        model.setCategory(food)
        settle()
        val actual = listOf(before, model.summary.value?.top?.map { it.name })

        // Check
        assertEquals(expected, actual)
    }
}
