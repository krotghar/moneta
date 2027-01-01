package app.moneta.feature.budget.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.budget.AllocationEdit
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.designsystem.undo.UndoRefused
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.repository.CategoryRepository
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth
import kotlin.coroutines.cancellation.CancellationException

/**
 * Writes of the month table: one at a time, in the order asked, each one a step of [UndoHistory]. The month always comes
 * from the caller: an action belongs to the month it was made on, not to the one shown when it is written.
 */
class BudgetTableViewModel(
    private val service: BudgetService,
    private val categories: CategoryRepository,
    private val undo: UndoHistory,
) : ViewModel() {
    private val messageChannel = Channel<String>(Channel.BUFFERED)
    private val turn = Mutex()
    private var pending = 0
    private var pendingWrites = 0

    /** Steps recorded so far: tells whether the writes Ctrl/Cmd+Z waited for made one. */
    private var recorded = 0

    /** Failed actions and actions that had nothing to do; a done one is told by [UndoHistory]. */
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    /** The same of the writes asked for on a narrow window: the ones of the table wait for the table. */
    private val phoneChannel = Channel<String>(Channel.BUFFERED)
    val phoneMessages: Flow<String> = phoneChannel.receiveAsFlow()

    /** A typed or an offered amount that did not get to the budget; told when the table is on the screen. */
    fun notWritten(text: String) {
        viewModelScope.launch {
            // The table may be leaving: the message waits for the one that comes after it.
            yield()
            messageChannel.send(text)
        }
    }

    /**
     * [shown] — the amount an addition was offered for: over another one nothing is written. [done] tells whether it went
     * through: a form stays open when it did not.
     */
    internal fun write(
        categoryId: CategoryId,
        name: String,
        month: YearMonth,
        input: AllocationInput,
        shown: Money? = null,
        done: (Boolean) -> Unit = {},
    ) = act(done = done) {
        val currency = (service.observeMonth(month).first() as? BudgetSnapshot.Ready)?.month?.mainCurrency
            ?: throw DomainException.InvalidInput("Бюджет не настроен")
        val edit = service.edit(month) { now ->
            val amount = input.over(now[categoryId], currency)
            if (shown != null && (now[categoryId] ?: Money(0, shown.currency)) != shown) {
                throw DomainException.Conflict("Суммы изменились, повторите")
            }
            mapOf(categoryId to amount)
        }
        record(edit, undone = { edit.changes.single().let { "Вернули: $name, ${AllocateEditor.plain(it.after)} → ${AllocateEditor.plain(it.before)}" } }) {
            "$name: ${AllocateEditor.plain(edit.changes.single().after)}"
        }
    }

    fun move(from: CategoryId?, to: CategoryId?, month: YearMonth, amount: Money, text: String, done: (Boolean) -> Unit = {}) = act(done = done) {
        val edit = service.move(from, to, month, amount)
        record(edit, whole = true) { text }
    }

    fun fillAsLastMonth(month: YearMonth) = act {
        val budget = latest(month) ?: return@act
        val plan = AllocateBulk.lastMonth(rowsOf(budget), budget.mainCurrency)
        if (plan.isEmpty) return@act
        val edit = apply(month, budget.mainCurrency, plan)
        record(edit) { "Как в ${RuDates.prepositional(month.minusMonth())}: конвертов — ${edit.changes.size}" }
    }

    /** [onPhone] — the step offers «Вернуть» on a narrow window too. */
    fun coverAll(month: YearMonth, onPhone: Boolean = false) = act(say = if (onPhone) phoneChannel else messageChannel) {
        val budget = latest(month) ?: return@act
        val free = budget.free?.total ?: return@act
        val plan = AllocateBulk.coverAll(rowsOf(budget), free)
        if (plan.isEmpty) {
            // Nothing in the red any more — nothing to say; no free money is worth telling.
            if (!plan.wanted.isZero) (if (onPhone) phoneChannel else messageChannel).send(AllocateBulk.doneText(plan))
            return@act
        }
        record(apply(month, budget.mainCurrency, plan), onPhone = onPhone) { AllocateBulk.doneText(plan) }
    }

    /** Writes a whole form of [amounts] in one step. */
    fun assign(month: YearMonth, amounts: Map<CategoryId, Money>, done: (Boolean) -> Unit) = act(done = done) {
        val edit = service.edit(month) { amounts }
        record(edit) { "Распределено, конвертов: ${edit.changes.size}" }
    }

    fun release(categoryId: CategoryId, name: String) = act {
        record(service.release(categoryId)) { "$name: остаток возвращён в Свободные" }
    }

    /**
     * `false` — nothing is being written: Ctrl/Cmd+Z is the shell's. When none of the writes waited for makes a step (all
     * rejected or changed nothing), the edit before them stays.
     */
    fun undoAfterWrites(): Boolean {
        if (pending == 0) return false
        val awaited = pendingWrites > 0
        val before = recorded
        act(write = false) { if (!awaited || recorded != before) undo.undoLast() }
        return true
    }

    private suspend fun latest(month: YearMonth): BudgetUiState.Ready? = BudgetUiMapper.budget(
        service.latestMonth(month),
        categories.observeCategories(includeArchived = true).first(),
        emptyList(),
    ) as? BudgetUiState.Ready

    /** Writes [plan] only over the very amounts it was made from. */
    private suspend fun apply(month: YearMonth, currency: CurrencyCode, plan: AllocatePlan): AllocationEdit = service.edit(month) { now ->
        if (plan.before.keys.any { id -> now[id]?.let { it.currency != currency } == true }) {
            throw DomainException.Conflict("Сумма конверта в другой валюте")
        }
        if (plan.before.any { (categoryId, before) -> (now[categoryId] ?: Money(0, before.currency)) != before }) {
            throw DomainException.Conflict("Суммы изменились, повторите")
        }
        plan.after
    }

    private fun record(
        edit: AllocationEdit,
        whole: Boolean = false,
        undone: (() -> String)? = null,
        onPhone: Boolean = false,
        text: () -> String,
    ) {
        if (edit.isEmpty) return
        recorded++
        undo.record(text(), undone?.invoke(), onPhone) {
            try {
                service.revert(edit, whole)
            } catch (_: DomainException.Conflict) {
                throw UndoRefused("Не вернуть: конверт с тех пор изменили")
            }
        }
    }

    private fun act(
        write: Boolean = true,
        done: (Boolean) -> Unit = {},
        say: Channel<String> = messageChannel,
        action: suspend () -> Unit,
    ) {
        pending++
        if (write) pendingWrites++
        viewModelScope.launch {
            try {
                // A write half done when the screen goes would leave no step to take it back.
                withContext(NonCancellable) {
                    turn.withLock {
                        try {
                            action()
                            done(true)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Throwable) {
                            // Throwable: a failure in the browser's database is not an Exception.
                            say.send("Не получилось: ${error.message}")
                            done(false)
                        }
                    }
                }
            } finally {
                pending--
                if (write) pendingWrites--
            }
        }
    }
}
