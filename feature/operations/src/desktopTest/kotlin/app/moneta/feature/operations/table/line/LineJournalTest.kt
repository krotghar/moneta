package app.moneta.feature.operations.table.line

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.table.TableStand
import app.moneta.feature.operations.table.UndoTurns
import app.moneta.feature.operations.table.december
import app.moneta.feature.operations.table.logic.TableRefs
import app.moneta.feature.operations.table.standToday
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** As `Main.immediate`: runs at once where it is called and queues only when asked to, as `yield` does. */
private class Immediate(private val queue: CoroutineDispatcher) : CoroutineDispatcher() {
    override fun isDispatchNeeded(context: CoroutineContext): Boolean = false

    override fun dispatch(context: CoroutineContext, block: Runnable) = queue.dispatch(context, block)
}

class LineJournalTest {
    private val stand = TableStand()
    private val rules = stand.koin.get<RecurringOperationRepository>()
    private val payees = stand.koin.get<PayeeRepository>()
    private val accounts = stand.koin.get<AccountRepository>()
    private val categories = stand.koin.get<CategoryRepository>()
    private val turns = UndoTurns(stand.undo, CoroutineScope(SupervisorJob() + Immediate(stand.dispatcher)))
    private val told = mutableListOf<String>()
    private val failed = mutableListOf<LineDraft>()
    private val journal = LineJournal(stand.koin.get<OperationRepository>(), rules, payees, turns) { told += it }

    @AfterTest
    fun tearDown() = stand.close()

    private class Seed(val card: AccountId, val cafe: CategoryId, val refs: TableRefs, val line: LineDraft)

    private fun seed(): Seed = stand.run {
        val card = stand.account("Карта")
        val cafe = stand.category("Кафе")
        val refs = TableRefs(
            accounts.observeAccounts(includeArchived = true).first(),
            categories.observeCategories(includeArchived = true).first(),
            payees.observePayees().first(), emptyList(), null, null, emptyMap(), standToday,
        )
        Seed(card, cafe, refs, LineDraft(EntryKind.Expense, december(24), card, payee = "Кофе", categoryId = cafe, amount = "1500"))
    }

    private fun add(seed: Seed, line: LineDraft = seed.line) {
        val job = journal.add(line, seed.refs) { failed += it }
        stand.run { job.join() }
    }

    private fun undo() = stand.run { stand.undo.undoLast() }

    private fun names(): List<String> = stand.run { payees.observePayees().first().map { it.name } }

    private fun amounts(): List<Long> = stand.all().map { (it.details as OperationDetails.Expense).amountMinor }

    private fun planned(): List<LocalDate> = stand.run { rules.observeRecurringOperations().first().map { it.rule.startDate } }

    private fun notice(): String? = stand.undo.notice.value?.text?.replace(Regex("[\\u00A0\\u2006\\u2009\\u202F]"), " ")?.replace("\u2060", "")

    @Test
    fun `WHEN a line with a new payee is added EXPECT the operation, the payee and one step`() {
        // Prepare
        val seed = seed()
        val expected = listOf<Any?>(listOf(150_000L), listOf("Кофе"), "Записано: Кофе · −1 500 ֏")

        // Do
        add(seed)
        val actual = listOf<Any?>(amounts(), names(), notice())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the added line is undone EXPECT neither the operation nor the payee it made`() {
        // Prepare
        val seed = seed()
        add(seed)
        val expected = emptyList<Long>() to emptyList<String>()

        // Do
        undo()
        val actual = amounts() to names()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the payee was there before the line EXPECT it kept by the undo`() {
        // Prepare
        val seed = seed()
        stand.run { stand.payee("кофе") }
        add(seed)
        val expected = emptyList<Long>() to listOf("кофе")

        // Do
        undo()
        val actual = amounts() to names()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another operation took the new payee EXPECT it kept by the undo`() {
        // Prepare
        val seed = seed()
        add(seed)
        stand.run { stand.add(december(1), OperationDetails.Expense(seed.card, 100, null, payees.findByName("Кофе"))) }
        val expected = listOf(100L) to listOf("Кофе")

        // Do
        undo()
        val actual = amounts() to names()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the added operation was changed EXPECT it kept by the undo`() {
        // Prepare
        val seed = seed()
        add(seed)
        stand.run { stand.operations.markReconciled(setOf(stand.operations.observeOperations().first().single().id)) }
        val expected = listOf(150_000L) to listOf("Кофе")

        // Do
        undo()
        val actual = amounts() to names()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family changed the added operation EXPECT the undo to say why it stays`() {
        // Prepare
        val seed = seed()
        add(seed)
        stand.run {
            val id = stand.operations.observeOperations().first().single().id
            stand.operations.change(setOf(id)) { OperationInput(it.date, it.details, "семья", it.tagIds) }
        }
        val expected = listOf(150_000L) to "Не вернуть: операцию с тех пор изменили"

        // Do
        undo()
        val actual = amounts() to notice()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the date is after today EXPECT a payment waiting and the undo to take it away`() {
        // Prepare
        val seed = seed()
        val later = LocalDate(2027, 1, 5)
        val expected = listOf<Any?>(
            listOf(later), emptyList<Long>(), "Запланировано на 5 янв 2027: Кофе · −1 500 ֏", emptyList<LocalDate>(), emptyList<String>(),
        )

        // Do
        add(seed, seed.line.copy(date = later))
        val before = listOf<Any?>(planned(), amounts(), notice())
        undo()
        val actual = before + listOf<Any?>(planned(), names())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the category is deleted before the write EXPECT the line back, told, and no payee left`() {
        // Prepare
        val seed = seed()
        stand.run { categories.delete(seed.cafe) }
        val expected = listOf<Any>(
            listOf(seed.line), listOf("Не записано: 24.12, Кофе, 1500 — счёт или категория были удалены"),
            emptyList<String>(), emptyList<Long>(),
        )

        // Do
        add(seed)
        val actual = listOf<Any>(failed, told, names(), amounts())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the write fails EXPECT add to have returned first and the line given back after the next one is begun`() {
        // Prepare
        val seed = seed()
        stand.run { categories.delete(seed.cafe) }
        var shown = seed.line
        val seen = mutableListOf<String>()
        val expected = 0 to listOf("next")

        // Do
        val job = journal.add(seed.line, seed.refs) { seen += shown.payee }
        val returned = seen.size
        shown = seed.line.next().copy(payee = "next")
        stand.run { job.join() }
        val actual = returned to seen

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the line cannot be written at all EXPECT it still given back only after add has returned`() {
        // Prepare
        val seed = seed()
        val line = seed.line.copy(accountId = null)
        val expected = 0 to listOf(line)

        // Do
        val job = journal.add(line, seed.refs) { failed += it }
        val returned = failed.size
        stand.run { job.join() }
        val actual = returned to failed

        // Check
        assertEquals<Pair<Int, List<LineDraft>>>(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z comes right after the add EXPECT that line taken back and not the one before`() {
        // Prepare
        val seed = seed()
        add(seed, seed.line.copy(payee = "", amount = "100"))
        val expected = listOf(10_000L)

        // Do
        journal.add(seed.line, seed.refs) { failed += it }
        turns.undoAfterWrites()
        stand.run { turns.write { } }
        val actual = amounts()

        // Check
        assertEquals(expected, actual)
    }
}
