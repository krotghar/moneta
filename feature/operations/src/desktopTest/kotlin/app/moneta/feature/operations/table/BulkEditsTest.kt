package app.moneta.feature.operations.table

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.operation.primaryAccountId
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.feature.operations.table.logic.FieldEdit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class BulkEditsTest {
    private val stand = TableStand()
    private val edits = stand.koin.get<OperationEdits>()
    private val messages = mutableListOf<String>()
    private val collecting = CoroutineScope(stand.dispatcher).launch { edits.messages.collect { messages += it } }

    @AfterTest
    fun tearDown() {
        collecting.cancel()
        stand.close()
    }

    private class Seed(val card: AccountId, val food: CategoryId, val taxi: CategoryId, val cafe: CategoryId)

    private fun seed(): Seed = stand.run {
        Seed(stand.account("Card"), stand.category("Food"), stand.category("Taxi"), stand.category("Cafe"))
    }

    private fun Seed.expenses(count: Int, category: CategoryId = food): List<OperationId> = stand.run {
        (1..count).map { stand.add(december(it), OperationDetails.Expense(card, 1_000L * it, category, null)) }
    }

    private fun setCategory(ids: List<OperationId>, category: CategoryId) = stand.run {
        edits.bulk.apply(ids.toSet(), 0, FieldEdit.SetCategory(category), emptySet(), incomeOnly = false).join()
    }

    private fun undo() = stand.run { stand.undo.undoLast() }

    private fun categories(ids: List<OperationId>): List<CategoryId?> = ids.map { stand.stored(it)?.details?.categoryId() }

    private fun comments(ids: List<OperationId>): List<String?> = ids.map { stand.stored(it)?.comment }

    private fun change(id: OperationId, details: OperationDetails? = null, comment: String? = null) = stand.run {
        stand.operations.change(setOf(id)) { it.toInput().copy(details = details ?: it.details, comment = comment ?: it.comment) }
    }

    private fun comment(id: OperationId, text: String) = stand.run { edits.apply(id, FieldEdit.SetComment(text)).join() }

    private fun notice(): String? = stand.undo.notice.value?.text

    @Test
    fun `WHEN eleven operations get a category and it is undone once EXPECT all returned`() {
        // Prepare
        val seed = seed()
        val ids = seed.expenses(11)
        setCategory(ids, seed.taxi)
        val written = categories(ids) to notice()

        // Do
        undo()

        // Check
        val expected = (List(11) { seed.taxi } to "Taxi: 11 операций") to List(11) { seed.food }
        val actual = written to categories(ids)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation is reconciled between the choice and the write EXPECT its date kept`() {
        // Prepare
        val seed = seed()
        val ids = seed.expenses(2)
        val gate = CompletableDeferred<Unit>()
        stand.writeGate = gate
        val job = edits.bulk.apply(ids.toSet(), 0, FieldEdit.SetDate(december(20)), emptySet(), incomeOnly = false)
        stand.dispatcher.scheduler.runCurrent()
        stand.run { stand.operations.markReconciled(setOf(ids[0])) }

        // Do
        gate.complete(Unit)
        stand.run { job.join() }

        // Check
        val expected = listOf(december(1), december(20)) to "Дата: 20 дек: изменено 1 из 2 · пропущено: 1 сверена"
        val actual = ids.map { stand.stored(it)!!.date } to notice()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN family writes a comment before the write EXPECT category written and the comment kept`() {
        // Prepare
        val seed = seed()
        val ids = seed.expenses(2)
        val gate = CompletableDeferred<Unit>()
        stand.writeGate = gate
        val job = edits.bulk.apply(ids.toSet(), 0, FieldEdit.SetCategory(seed.taxi), emptySet(), incomeOnly = false)
        stand.dispatcher.scheduler.runCurrent()
        change(ids[0], comment = "family")

        // Do
        gate.complete(Unit)
        stand.run { job.join() }

        // Check
        val expected = listOf(seed.taxi, seed.taxi) to listOf("family", null)
        val actual = categories(ids) to comments(ids)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN family recategorized two of eleven EXPECT nine returned and the step over`() {
        // Prepare
        val seed = seed()
        val ids = seed.expenses(11)
        comment(ids[0], "mine")
        setCategory(ids, seed.taxi)
        ids.take(2).forEach { change(it, OperationDetails.Expense(seed.card, 5, seed.cafe, null)) }

        // Do
        undo()
        val refused = categories(ids) to notice()
        undo()

        // Check
        val expected = (List(2) { seed.cafe } + List(9) { seed.food } to "Возвращено не всё: 9 из 11, остальные с тех пор изменили") to null
        val actual = refused to stand.stored(ids[0])!!.comment
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN family recategorized all of them EXPECT nothing returned and the step kept`() {
        // Prepare
        val seed = seed()
        val ids = seed.expenses(2)
        comment(ids[0], "mine")
        setCategory(ids, seed.taxi)
        ids.forEach { change(it, OperationDetails.Expense(seed.card, 5, seed.cafe, null)) }
        undo()
        val refused = Triple(categories(ids), notice(), stand.stored(ids[0])!!.comment)
        ids.forEach { change(it, OperationDetails.Expense(seed.card, 5, seed.taxi, null)) }

        // Do
        stand.run { stand.undo.undo(stand.undo.notice.value!!) }

        // Check
        val expected = Triple(List(2) { seed.cafe }, "Не вернуть: операции с тех пор изменили", "mine") to List(2) { seed.food }
        val actual = refused to categories(ids)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the earlier category of one is deleted EXPECT it back with its operation`() {
        // Prepare
        val seed = seed()
        val ids = seed.expenses(1, seed.food) + seed.expenses(1, seed.cafe)
        setCategory(ids, seed.taxi)
        stand.run { stand.koin.get<CategoryRepository>().delete(seed.cafe) }

        // Do
        undo()

        // Check
        val expected = listOf(seed.food, seed.cafe) to true
        val actual = categories(ids) to
            stand.run { stand.koin.get<CategoryRepository>().observeCategories().first().any { it.id == seed.cafe } }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN family deleted one of the edited operations EXPECT it left deleted by the undo`() {
        // Prepare
        val seed = seed()
        val ids = seed.expenses(2)
        setCategory(ids, seed.taxi)
        stand.run { stand.operations.delete(ids[0]) }

        // Do
        undo()

        // Check
        val expected = listOf(null, seed.food) to "Возвращено не всё: 1 из 2, остальные с тех пор изменили"
        val actual = categories(ids) to notice()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN every operation has the category already EXPECT a message and no step`() {
        // Prepare
        val seed = seed()
        val ids = seed.expenses(2)

        // Do
        setCategory(ids, seed.food)

        // Check
        val expected = listOf("Ничего не изменилось: у всех уже „Food“") to null
        val actual = messages.toList() to notice()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the chosen category is deleted meanwhile EXPECT a message and nothing written`() {
        // Prepare
        val seed = seed()
        val ids = seed.expenses(2)
        stand.run { stand.koin.get<CategoryRepository>().delete(seed.cafe) }

        // Do
        setCategory(ids, seed.cafe)

        // Check
        val expected = Triple(listOf("Категория удалена"), listOf(seed.food, seed.food), null)
        val actual = Triple(messages.toList(), categories(ids), notice())
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the last operations of an account are moved, it is deleted and the move undone EXPECT the account back with them`() {
        // Prepare
        val seed = seed()
        val ids = seed.expenses(2)
        val wallet = stand.run { stand.account("Wallet") }
        stand.run {
            edits.bulk.apply(stand.all().mapTo(mutableSetOf()) { it.id }, 0, FieldEdit.SetAccount(wallet), emptySet(), incomeOnly = false).join()
            stand.koin.get<AccountRepository>().delete(seed.card)
        }

        // Do
        undo()

        // Check
        val expected = listOf(seed.card, seed.card) to true
        val actual = ids.map { stand.stored(it)!!.details.primaryAccountId() } to
            stand.run { stand.koin.get<AccountRepository>().observeAccounts().first().any { it.id == seed.card } }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation of a goal is moved to another account with the rest EXPECT it left`() {
        // Prepare
        val seed = seed()
        val ids = seed.expenses(2)
        val wallet = stand.run { stand.account("Wallet") }
        stand.run {
            val deposit = stand.account("Deposit", inBudget = false)
            val goals = stand.koin.get<SavingsGoalRepository>()
            goals.link(ids[0], december(1), goals.create(deposit, SavingsGoalInput("Trip", 10_000, null)))
        }

        // Do
        stand.run { edits.bulk.apply(ids.toSet(), 0, FieldEdit.SetAccount(wallet), emptySet(), incomeOnly = false).join() }

        // Check
        val expected = listOf(seed.card, wallet) to "Счёт: Wallet: изменено 1 из 2 · пропущено: 1 связана с целью"
        val actual = ids.map { stand.stored(it)!!.details.primaryAccountId() } to notice()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN several are deleted with planned rows selected and undone EXPECT all back by one step`() {
        // Prepare
        val seed = seed()
        val ids = seed.expenses(3)
        stand.run { edits.bulk.delete(ids.toSet(), planned = 2).join() }
        val deleted = stand.all().size to notice()

        // Do
        undo()

        // Check
        val expected = (0 to "Удалено 3 из 5 · пропущено: 2 плановые") to ids.toSet()
        val actual = deleted to stand.all().mapTo(mutableSetOf()) { it.id }.toSet()
        assertEquals(expected, actual)
    }

    private fun payment(date: LocalDate, details: OperationDetails): OccurrenceKey = stand.run {
        val id = stand.koin.get<RecurringOperationRepository>()
            .create(RecurringOperationInput(details, null, RecurrenceRule(date, null, PeriodUnit.MONTH, 1)))
        OccurrenceKey(id, date)
    }

    private fun handled(): Set<OccurrenceKey> = stand.run { stand.koin.get<RecurringOperationRepository>().observeHandled().first() }

    @Test
    fun `WHEN everything waiting is posted EXPECT only what is due this month and needs no choice`() {
        // Prepare
        val seed = seed()
        val dollars = stand.run { stand.account("Dollars", currency = CurrencyCode("USD")) }
        val rent = OperationDetails.Expense(seed.card, 1_000, seed.food, null)
        val due = (1..5).map { payment(december(it), rent) }
        val pastMonth = payment(LocalDate(2026, 11, 28), rent)
        val exchange = payment(december(10), OperationDetails.Transfer(dollars, 100, seed.card, 40_000, null))
        val coming = payment(december(28), rent)

        // Do
        stand.run { edits.bulk.post(due + pastMonth + exchange + coming).join() }

        // Check
        val expected = Triple(due.toSet(), 5, "Проведено 5 из 8 · 1 за прошлый месяц · 1 нужна форма · 1 ещё не наступила")
        val actual = Triple(handled(), stand.all().size, notice())
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the third of five postings fails EXPECT the two posted with a step and the rest named`() {
        // Prepare
        val seed = seed()
        val rent = OperationDetails.Expense(seed.card, 1_000, seed.food, null)
        val keys = (1..5).map { payment(december(it), rent) }
        stand.postsBeforeFailure = 2
        stand.run { edits.bulk.post(keys).join() }
        val posted = Triple(handled(), notice(), messages.toList())

        // Do
        undo()

        // Check
        val expected = Triple(setOf(keys[0], keys[1]), "Проведено 2 из 5 · 3 не записаны", listOf("Не удалось сохранить")) to
            (emptySet<OccurrenceKey>() to 0)
        val actual = posted to (handled() to stand.all().size)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only payments of a past month wait EXPECT a message with the way to post them`() {
        // Prepare
        val seed = seed()
        val key = payment(LocalDate(2026, 11, 28), OperationDetails.Expense(seed.card, 1_000, seed.food, null))

        // Do
        stand.run { edits.bulk.post(listOf(key)).join() }

        // Check
        val expected = listOf("Ничего не проведено · 1 за прошлый месяц: проведите по одному, там спросим дату") to null
        val actual = messages.toList() to notice()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one of the posted operations is changed and the posting undone EXPECT it kept and the other awaited`() {
        // Prepare
        val seed = seed()
        val rent = OperationDetails.Expense(seed.card, 1_000, seed.food, null)
        val keys = listOf(payment(december(1), rent), payment(december(2), rent))
        stand.run { edits.bulk.post(keys).join() }
        val changed = stand.all().single { it.recurringOperationId == keys[0].recurringOperationId }.id
        change(changed, comment = "family")

        // Do
        undo()

        // Check
        val expected = Triple(listOf(changed), setOf(keys[0]), "Возвращено не всё: 1 из 2, остальные с тех пор изменили")
        val actual = Triple(stand.all().map { it.id }, handled(), notice())
        assertEquals(expected, actual)
    }
}
