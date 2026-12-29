package app.moneta.feature.operations.table.line

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.undo.UndoRefused
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.operation.primaryAccountId
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.feature.operations.table.Added
import app.moneta.feature.operations.table.UndoTurns
import app.moneta.feature.operations.table.toInput
import app.moneta.feature.operations.table.goneText
import app.moneta.feature.operations.table.logic.TableRefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.yield

internal class LineJournal(
    private val operations: OperationRepository,
    private val recurring: RecurringOperationRepository,
    private val payees: PayeeRepository,
    private val turns: UndoTurns,
    private val tell: (String) -> Unit,
    private val onAdded: (Added) -> Unit,
) {
    /**
     * Never suspends: the caller goes on to the next line in the same key event. [onFailed] gets [line] back when
     * nothing of it is written, never before this call has returned. Goals are not asked here: that is the caller's
     * [LineDraft.check].
     */
    fun add(line: LineDraft, refs: TableRefs, onFailed: (LineDraft) -> Unit): Job = turns.launchWrite {
        var created: PayeeId? = null
        val ready: LineCheck.Ready
        val takeBack: suspend () -> Unit
        try {
            ready = line.check(refs, goalAccounts = emptySet()) as? LineCheck.Ready
                ?: throw DomainException.InvalidInput("The line cannot be written")
            val payee = if (ready.payee.isEmpty()) {
                null
            } else {
                payees.findByName(ready.payee) ?: payees.create(ready.payee).also { created = it }
            }
            val input = ready.input.copy(details = ready.input.details.withPayee(payee))
            takeBack = if (ready.plan) plan(input) else create(input)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            // Throwable: a failure in the browser's database is not an Exception.
            created?.let { deleteUnused(it) }
            // A failure before the first suspension would otherwise come back before the line is cleared.
            yield()
            onFailed(line)
            tell(failureOf(line, refs, error))
            return@launchWrite
        }
        val newPayee = created
        turns.record(textOf(ready, refs)) {
            takeBack()
            newPayee?.let { deleteUnused(it) }
        }
    }

    private suspend fun create(input: OperationInput): suspend () -> Unit {
        val id = operations.create(input)
        onAdded(Added.Operation(id))
        return {
            val deleted = operations.deleteAll(setOf(id)) { it.toInput() == input && !it.reconciled }
            if (deleted.isEmpty()) throw UndoRefused("Не вернуть: операцию с тех пор изменили")
        }
    }

    /** Nothing is read after the write: a failure there would report a written line as lost, to be typed again. */
    private suspend fun plan(input: OperationInput): suspend () -> Unit {
        val rule = OneTimePlan.input(input)
        val id = recurring.create(rule)
        onAdded(Added.Plan(id))
        return {
            if (recurring.observeRecurringOperation(id).first()?.toInput() != rule) throw UndoRefused("Не вернуть: платёж с тех пор изменили")
            if (recurring.observeHandled().first().any { it.recurringOperationId == id }) {
                throw UndoRefused("Не вернуть: платёж уже проведён или пропущен")
            }
            recurring.delete(id)
        }
    }

    private suspend fun deleteUnused(id: PayeeId) {
        try {
            payees.delete(id)
        } catch (_: DomainException) {
            // Another operation took this payee meanwhile, or it is deleted already.
        }
    }

    private fun OperationDetails.withPayee(id: PayeeId?): OperationDetails = when (this) {
        is OperationDetails.Expense -> copy(payeeId = id)
        is OperationDetails.Income -> copy(payeeId = id)
        is OperationDetails.Transfer, is OperationDetails.Debt -> this
    }

    private fun textOf(ready: LineCheck.Ready, refs: TableRefs): String {
        val details = ready.input.details
        fun account(id: AccountId) = refs.names.accounts[id]?.name.orEmpty()
        val title = if (details is OperationDetails.Transfer) {
            "${account(details.fromAccountId)} → ${account(details.toAccountId)}"
        } else {
            ready.payee.ifEmpty { null }
                ?: details.categoryId()?.let { refs.names.categories[it]?.name }
                ?: "Без получателя"
        }
        val (minor, sign) = when (details) {
            is OperationDetails.Expense -> details.amountMinor to AmountSign.Minus
            is OperationDetails.Income -> details.amountMinor to AmountSign.Plus
            is OperationDetails.Transfer -> details.fromAmountMinor to AmountSign.None
            is OperationDetails.Debt -> details.amountMinor to AmountSign.None
        }
        val amount = refs.names.accounts[details.primaryAccountId()]?.let { formatAmount(Money(minor, it.currency), sign) }
        val head = if (ready.plan) "Запланировано на ${RuDates.dayMonthShort(ready.input.date, refs.today)}" else "Записано"
        return listOfNotNull("$head: $title", amount).joinToString(" · ")
    }

    private fun failureOf(line: LineDraft, refs: TableRefs, error: Throwable): String {
        val typed = listOf(LineDate.text(line.date, refs.today), line.payee.trim(), line.comment.trim(), line.amount.trim())
            .filter { it.isNotEmpty() }
            .joinToString(", ")
        val reason = when (error) {
            is DomainException.NotFound -> goneText(error)?.replaceFirstChar { it.lowercase() } ?: "счёт или категория были удалены"
            else -> "не удалось сохранить"
        }
        return "Не записано: $typed — $reason"
    }
}
