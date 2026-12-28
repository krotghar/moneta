package app.moneta.feature.reconcile.logic

import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.designsystem.undo.takeBack
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

/**
 * The actions of the wide reconciliation and how to take each back. One per app: a write and its undo step outlive the
 * screen. A write never goes over what the user has not seen. [scope] runs on the main thread, as [undo] wants.
 */
internal class ReconcileEdits(
    private val operations: OperationRepository,
    private val accounts: AccountRepository,
    private val goals: SavingsGoalRepository,
    private val recurring: RecurringOperationRepository,
    private val undo: UndoHistory,
    private val scope: CoroutineScope,
) {
    private val messageChannel = Channel<String>(Channel.BUFFERED)

    /** Why an action was not written. */
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    private val turn = Mutex()
    private var waiting = 0
    private var writes = 0
    private var recorded = 0

    fun fixAmount(shown: Operation, accountId: AccountId, amountMinor: Long): Job = write {
        val currencies = currencies()
        var written: OperationDetails? = null
        val before = changeShown(shown, { sameMoney(it, shown) }) { fresh ->
            withAmount(fresh.details, accountId, amountMinor, currencies)
                ?.takeIf { it != fresh.details }
                ?.let { details -> fresh.toInput(details).also { written = details } }
        } ?: return@write
        val ours = written ?: return@write
        record("Сумма поправлена по выписке") { restoreAmount(before, ours) }
    }

    fun markMatched(shown: List<Operation>): Job = write {
        val byId = shown.associateBy { it.id }
        var refused = false
        val changed = operations.setReconciled(byId.keys, true) { fresh ->
            val same = byId[fresh.id]?.let { sameMoney(fresh, it) } == true
            if (!same) refused = true
            same
        }
        if (refused) messageChannel.send(CHANGED)
        if (changed.isEmpty()) return@write
        record("Отмечено сверенными: ${changed.size}") {
            // A mark the family has put on another sum since is theirs.
            operations.setReconciled(changed, false) { fresh -> byId[fresh.id]?.let { sameMoney(fresh, it) } == true }
        }
    }

    /** The step brings the operation back only as this deletion has left it: a payment posted again since stays one. */
    fun delete(shown: Operation): Job = write {
        var refusal = GONE
        val deleted = operations.deleteAll(setOf(shown.id)) { fresh -> looksSame(fresh, shown).also { if (!it) refusal = CHANGED } }.singleOrNull()
        if (deleted == null) {
            messageChannel.send(refusal)
        } else {
            record(ReconcileTexts.MESSAGE_DELETED) { operations.takeBack(deleted, recurring) }
        }
    }

    fun move(shown: Operation, accountId: AccountId, target: AccountId): Job = write {
        if (goals.goalOf(shown.id) != null) {
            messageChannel.send(LINKED_TO_GOAL)
            return@write
        }
        val accountList = accounts.observeAccounts(includeArchived = true).first().associateBy { it.id }
        val account = accountList[target]
        if (account == null) {
            messageChannel.send(ACCOUNT_GONE)
            return@write
        }
        if (account.archived || account.currency != accountList[accountId]?.currency) {
            messageChannel.send(ReconcileTexts.MESSAGE_FAILED)
            return@write
        }
        val before = changeShown(shown, { sameMoney(it, shown) }) { fresh ->
            // The other side of a transfer cannot become this one too.
            withAccount(fresh.details, accountId, target)
                ?.takeUnless { it is OperationDetails.Transfer && it.fromAccountId == it.toAccountId }
                ?.let { fresh.toInput(it) }
        } ?: return@write
        record("Перенесена на счёт «${account.name}»") { restoreAccount(before, accountId, target) }
    }

    fun ignoreRow(session: KeptSession, index: Int) {
        val statement = session.statement() ?: return
        if (index in session.state.value.ignored) return
        session.state.update { it.copy(ignored = it.ignored + index) }
        record(ReconcileTexts.MESSAGE_ROW_HIDDEN) {
            check(session.statement() === statement) { "Another statement" }
            session.state.update { it.copy(ignored = it.ignored - index) }
        }
    }

    fun keepOperation(session: KeptSession, id: OperationId) {
        val statement = session.statement() ?: return
        if (id in session.state.value.kept) return
        session.state.update { it.copy(kept = it.kept + id) }
        record(ReconcileTexts.MESSAGE_KEPT) {
            check(session.statement() === statement) { "Another statement" }
            session.state.update { it.copy(kept = it.kept - id) }
        }
    }

    /**
     * [change] switches the account or the file and so drops the decisions; the step brings back those of [before]. No
     * step when there was no statement to lose.
     */
    fun replaceSession(
        session: KeptSession,
        text: String,
        before: ReconcileSession = session.state.value,
        change: () -> Unit,
    ) {
        change()
        val after = session.state.value
        if (before.file !is FileState.Loaded) return
        // The same file picked again is another instance, and its decisions are gone all the same.
        if (before.file === after.file && before.accountId == after.accountId) return
        record(text) {
            val now = session.state.value
            check(now.file === after.file && now.accountId == after.accountId) { "Another statement" }
            session.state.value = now.copy(
                accountId = before.accountId,
                file = before.file,
                page = before.page,
                ignored = before.ignored,
                kept = before.kept,
                showMatched = before.showMatched,
            )
        }
    }

    /**
     * Ctrl/Cmd+Z: `false` — nothing is under way, and the combination is the shell's. Otherwise it waits for the writes
     * and takes back what they did; if none of them made a step, nothing: the step before is not what the user meant.
     */
    fun undoAfterWrites(): Boolean {
        if (waiting == 0) return false
        val awaited = writes > 0
        val before = recorded
        waiting++
        scope.launch { turn.withLock { if (!awaited || recorded != before) undo.undoLast() } }.invokeOnCompletion { waiting-- }
        return true
    }

    /** Counted at once, before the coroutine gets to run: the next key may come in the same frame. */
    private fun write(block: suspend () -> Unit): Job {
        waiting++
        writes++
        val job = scope.launch {
            turn.withLock {
                try {
                    block()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Throwable) {
                    // Throwable: a failure in the browser's database is not an Exception.
                    messageChannel.send(ReconcileTexts.MESSAGE_FAILED)
                }
            }
        }
        job.invokeOnCompletion {
            waiting--
            writes--
        }
        return job
    }

    private fun record(text: String, takeBack: suspend () -> Unit) {
        recorded++
        undo.record(text, undo = takeBack)
    }

    /**
     * Writes what [change] makes of the fresh operation if [same] accepts it, in one transaction. Returns the operation
     * as it was, `null` — nothing was written, with a message when the operation is gone or not the shown one.
     */
    private suspend fun changeShown(
        shown: Operation,
        same: (Operation) -> Boolean,
        change: (Operation) -> OperationInput?,
    ): Operation? {
        var refusal: String? = GONE
        val written = operations.change(setOf(shown.id)) { fresh ->
            refusal = if (same(fresh)) null else CHANGED
            if (refusal == null) change(fresh) else null
        }
        refusal?.let { messageChannel.send(it) }
        return written.singleOrNull()
    }

    /** Puts back the amounts and the rate source that stood before [ours], and the mark. */
    private suspend fun restoreAmount(before: Operation, ours: OperationDetails) {
        val written = operations.change(setOf(before.id)) { fresh ->
            check(!fresh.reconciled && fresh.date == before.date && sides(fresh.details) == sides(ours)) { "Changed since" }
            fresh.toInput(withMoneyOf(fresh.details, before.details))
        }
        check(written.isNotEmpty()) { "The operation is gone" }
        if (before.reconciled) operations.setReconciled(setOf(before.id), true) { sameMoney(it, before) }
    }

    private suspend fun restoreAccount(before: Operation, accountId: AccountId, target: AccountId) {
        val written = operations.change(setOf(before.id), putBack = true) { fresh ->
            // The move cleared the mark: one that is there now was put after it.
            check(!fresh.reconciled) { "Reconciled since" }
            val details = checkNotNull(withAccount(fresh.details, target, accountId)) { "Not on that account any more" }
            fresh.toInput(details)
        }
        check(written.isNotEmpty()) { "The operation is gone" }
        if (before.reconciled) operations.setReconciled(setOf(before.id), true) { sameMoney(it, before) }
    }

    private suspend fun currencies(): Map<AccountId, CurrencyCode> =
        accounts.observeAccounts(includeArchived = true).first().associate { it.id to it.currency }

    private fun KeptSession.statement() = (state.value.file as? FileState.Loaded)?.statement

    private companion object {
        const val GONE = "Операции больше нет"
        const val CHANGED = "Операцию изменили, посмотрите строку ещё раз"
        const val ACCOUNT_GONE = "Счёт удалён — выберите другой"
        const val LINKED_TO_GOAL = "Операция связана с целью: счёт меняется в форме"
    }
}

private fun Operation.toInput(details: OperationDetails) = OperationInput(date, details, comment, tagIds)

/** The kind, the accounts and the amounts: what a reconciliation is about. */
private fun sides(details: OperationDetails): List<Any> = when (details) {
    is OperationDetails.Expense -> listOf("expense", details.accountId, details.amountMinor)
    is OperationDetails.Income -> listOf("income", details.accountId, details.amountMinor)
    is OperationDetails.Debt -> listOf("debt", details.direction, details.accountId, details.amountMinor)
    is OperationDetails.Transfer ->
        listOf("transfer", details.fromAccountId, details.fromAmountMinor, details.toAccountId, details.toAmountMinor)
}

private fun sameMoney(fresh: Operation, shown: Operation): Boolean =
    fresh.date == shown.date && sides(fresh.details) == sides(shown.details)

/** Everything the row of the table tells of the operation. */
private fun looksSame(fresh: Operation, shown: Operation): Boolean = fresh.date == shown.date &&
    fresh.details == shown.details && fresh.comment == shown.comment && fresh.reconciled == shown.reconciled

private fun withMoneyOf(details: OperationDetails, source: OperationDetails): OperationDetails = when {
    details is OperationDetails.Expense && source is OperationDetails.Expense ->
        details.copy(amountMinor = source.amountMinor, conversionSource = source.conversionSource)
    details is OperationDetails.Income && source is OperationDetails.Income ->
        details.copy(amountMinor = source.amountMinor, conversionSource = source.conversionSource)
    details is OperationDetails.Debt && source is OperationDetails.Debt -> details.copy(amountMinor = source.amountMinor)
    details is OperationDetails.Transfer && source is OperationDetails.Transfer ->
        details.copy(fromAmountMinor = source.fromAmountMinor, toAmountMinor = source.toAmountMinor)
    else -> error("Another kind of operation")
}
