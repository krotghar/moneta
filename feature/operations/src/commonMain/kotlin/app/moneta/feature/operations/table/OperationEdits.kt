package app.moneta.feature.operations.table

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.table.cellTextInMessage
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.designsystem.undo.UndoRefused
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.operation.payeeId
import app.moneta.core.model.operation.primaryAccountId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.feature.operations.entry.logic.postDate
import app.moneta.feature.operations.table.line.LineJournal
import app.moneta.feature.operations.table.logic.EditAccess
import app.moneta.feature.operations.table.logic.EditField
import app.moneta.feature.operations.table.logic.EditRules
import app.moneta.feature.operations.table.logic.FieldEdit
import app.moneta.feature.operations.table.logic.PostWay
import app.moneta.feature.operations.table.logic.TargetProblem
import app.moneta.feature.operations.table.logic.Targets
import app.moneta.feature.operations.table.logic.current
import app.moneta.feature.operations.table.logic.noCategoryTitle
import app.moneta.feature.operations.table.logic.normalized
import app.moneta.feature.operations.table.logic.postInput
import app.moneta.feature.operations.table.logic.primaryMinor
import app.moneta.feature.operations.table.logic.with
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.datetime.LocalDate
import kotlin.coroutines.cancellation.CancellationException

/** A new record of the table: an operation, or a payment planned for later. */
internal sealed interface Added {
    data class Operation(val id: OperationId) : Added

    data class Plan(val id: RecurringOperationId) : Added
}

/**
 * Writes the edits of the operations table and of its card, one field at a time, and records how to take each back. One
 * per app: an edit outlives the card it was typed in. [scope] runs on the main thread, as [undo] wants.
 */
internal class OperationEdits(
    private val operations: OperationRepository,
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val payees: PayeeRepository,
    private val goals: SavingsGoalRepository,
    private val recurring: RecurringOperationRepository,
    private val today: TodaySource,
    tags: TagRepository,
    undo: UndoHistory,
    scope: CoroutineScope,
) {
    private val turns = UndoTurns(undo, scope)

    private val addedRecords = MutableSharedFlow<Added>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** What the user has just added here, by the line or by the form. Nobody listens — nobody needs it later. */
    val added: Flow<Added> = addedRecords

    /** The same for the entry form in the card, which writes a whole operation. */
    val forms: FormJournal = FormJournal(operations, recurring, goals, turns, ::undoneText, ::delete) { addedRecords.tryEmit(it) }

    /** A message taken by a table that is just leaving waits for the next one. */
    private val messageChannel: Channel<String> = Channel(Channel.BUFFERED) { tell(it) }

    fun tell(message: String) {
        messageChannel.trySend(message)
    }

    val bulk: BulkEdits = BulkEdits(operations, accounts, categories, tags, goals, recurring, today, turns, ::tell)

    val lines: LineJournal = LineJournal(operations, recurring, payees, turns, ::tell) { addedRecords.tryEmit(it) }

    /** Why an edit was not written. */
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    /** What was typed in a cell of [title] and did not get to its operation. */
    fun notWritten(text: String, title: String) {
        tell("Не записано: ${cellTextInMessage(text)} \u2014 $title")
    }

    /** [onPhone] — the message of the step is shown on a narrow window too. */
    fun apply(id: OperationId, edit: FieldEdit, onPhone: Boolean = false, onWritten: () -> Unit = {}) = launchEdit(EDIT_NOT_FOUND) {
        val asked = edit.normalized()
        val references = references(id, asked)
        val previous = write(id, asked, references) ?: return@launchEdit
        turns.record(textOf(asked, previous, references), undoneText(asked, previous, references), onPhone) { takeBack(id, asked, previous) }
        onWritten()
    }

    /** Blank — no payee; a name nobody has yet makes a new one, which goes away with the undo. */
    fun setPayee(id: OperationId, name: String) = launchEdit(EDIT_NOT_FOUND) {
        val typed = name.trim()
        val existing = if (typed.isEmpty()) null else payees.findByName(typed)
        val created = if (typed.isEmpty() || existing != null) null else payees.create(typed)
        val edit = FieldEdit.SetPayee(existing ?: created)
        var previous: Operation? = null
        val references: References
        try {
            references = references(id, edit)
            previous = write(id, edit, references)
        } finally {
            if (created != null && previous == null) deleteUnused(created)
        }
        val before = previous ?: return@launchEdit
        turns.record(if (created != null) "Новый получатель: $typed" else textOf(edit, before, references), undoneText(edit, before, references)) {
            takeBack(id, edit, before)
            created?.let { deleteUnused(it) }
        }
    }

    /** Ctrl/Cmd+Z: `false` — no write is under way, and the combination is the shell's. See [UndoTurns.undoAfterWrites]. */
    fun undoAfterWrites(): Boolean = turns.undoAfterWrites()

    /** Its step brings the operation back with everything it was linked to: a goal, an occurrence of a rule. */
    fun delete(id: OperationId) = launchEdit(GONE, failed = "Не удалось удалить") {
        val undone = operations.stored(id)?.let { undoneText(it) }
        val deleted = operations.deleteAll(setOf(id))
        if (deleted.isEmpty()) throw DomainException.NotFound("Operation", id.value.toString())
        turns.record("Операция удалена", undone) {
            // The family's own deletion or edit of it stands.
            if (operations.restoreAll(deleted).isEmpty()) throw UndoRefused("Не вернуть: операцию с тех пор изменили")
        }
    }

    /**
     * «Провести» without the form, dated [date] or, without it, as the form would date it. [onForm] is called instead when
     * the occurrence needs the form after all ([PostWay.Form]).
     */
    fun post(key: OccurrenceKey, date: LocalDate? = null, onForm: () -> Unit = {}, onPosted: (OperationId) -> Unit = {}) =
        launchEdit(POST_NOT_FOUND, conflict = ALREADY_POSTED) {
            val rule = recurring.observeRecurringOperation(key.recurringOperationId).first()
                ?: throw DomainException.NotFound("RecurringOperation", key.recurringOperationId.value.toString())
            val day = today.observeToday().first()
            val accountList = accounts.observeAccounts(includeArchived = true).first()
            val goalAccounts = goals.observeGoals().first().filter { it.closedAt == null }.mapTo(mutableSetOf()) { it.accountId }
            val chosen = date ?: postDate(rule, key.date, day)
            val input = postInput(rule, chosen, accountList)
            if (input == null || chosen > day || PostWay.of(PlannedOccurrence(rule, key.date), accountList, day, goalAccounts) == PostWay.Form) {
                onForm()
                return@launchEdit
            }
            val posted = recurring.post(key.recurringOperationId, key.date, input)
            turns.record("Проведено ${RuDates.dayMonthShort(chosen, day)}") { operations.deleteUnchanged(posted, input) }
            onPosted(posted)
        }

    /** «Пропустить этот раз». */
    fun skip(key: OccurrenceKey) = launchEdit(POST_NOT_FOUND, conflict = ALREADY_POSTED) {
        val handled = key in recurring.observeHandled().first()
        val day = today.observeToday().first()
        // Refuses what is posted already.
        recurring.skip(key.recurringOperationId, key.date)
        // The second click on a card that is still there: one skip, one step.
        if (handled) return@launchEdit
        turns.record("Пропущено ${RuDates.dayMonthShort(key.date, day)}") { recurring.unskip(key.recurringOperationId, key.date) }
    }

    private fun launchEdit(notFound: String, conflict: String = FAILED, failed: String = FAILED, block: suspend () -> Unit): Job = turns.launchWrite {
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            // Throwable: a failure in the browser's database is not an Exception.
            messageChannel.send(
                when (error) {
                    is DomainException.NotFound -> goneText(error) ?: notFound
                    is DomainException.Conflict -> conflict
                    else -> failed
                },
            )
        }
    }

    /**
     * What the checks and the texts need, read before the transaction: inside it nothing can be waited for, and between
     * the write and the undo step nothing may fail.
     */
    private class References(
        val accounts: Map<AccountId, Account>,
        val categories: List<Category>,
        val payees: List<Payee>,
        val today: LocalDate,
        val linkedToGoal: Boolean,
    ) {
        fun noneTitle(operation: Operation): String = noCategoryTitle(operation.details, accounts)

        fun categoryName(id: CategoryId?, operation: Operation): String =
            categories.firstOrNull { it.id == id }?.name ?: noneTitle(operation)

        fun access(operation: Operation, edit: FieldEdit): EditAccess = EditRules.access(operation, edit.field, accounts, today, linkedToGoal)
    }

    private suspend fun references(id: OperationId, edit: FieldEdit) = References(
        accounts = accounts.observeAccounts(includeArchived = true).first().associateBy { it.id },
        categories = categories.observeCategories(includeArchived = true).first(),
        payees = payees.observePayees().first(),
        today = today.observeToday().first(),
        linkedToGoal = edit.field == EditField.Account && goals.goalOf(id) != null,
    )

    /** The operation as it was before [edit]; `null` when nothing was written, with a message unless the value is the same. */
    private suspend fun write(id: OperationId, edit: FieldEdit, references: References): Operation? {
        var refusal: String? = GONE
        val written = operations.change(setOf(id)) { fresh ->
            val access = references.access(fresh, edit)
            refusal = when {
                access is EditAccess.InForm -> access.reason
                access is EditAccess.None -> access.reason ?: FAILED
                fresh.current(edit) == edit -> null
                else -> refusalOf(fresh, edit, references)
            }
            if (refusal != null || fresh.current(edit) == edit) null else fresh.with(edit)
        }
        refusal?.let { messageChannel.send(it) }
        return written.singleOrNull()
    }

    private fun refusalOf(fresh: Operation, edit: FieldEdit, references: References): String? = when (edit) {
        is FieldEdit.SetCategory -> when (Targets.category(fresh, edit.id, references.categories, references.accounts)) {
            null -> null
            TargetProblem.Gone -> CATEGORY_GONE
            TargetProblem.Archived, TargetProblem.Unsuitable -> CATEGORY_UNSUITABLE
        }
        is FieldEdit.SetAccount -> when (Targets.account(fresh, edit.id, references.accounts)) {
            null -> null
            TargetProblem.Gone -> ACCOUNT_GONE
            TargetProblem.Archived, TargetProblem.Unsuitable -> ACCOUNT_UNSUITABLE
        }
        is FieldEdit.SetDate -> if (edit.date > references.today) FUTURE_DATE else null
        is FieldEdit.SetAmount, is FieldEdit.SetComment, is FieldEdit.SetPayee, is FieldEdit.SetTag -> null
    }

    /** Only the field of [edit], and only while it still holds what we wrote: a later edit matters more. */
    private suspend fun takeBack(id: OperationId, edit: FieldEdit, previous: Operation) {
        val references = references(id, edit)
        val written = operations.change(setOf(id), putBack = true) { fresh ->
            if (fresh.current(edit) == edit && references.access(fresh, edit) == EditAccess.Allowed) fresh.with(previous.current(edit)) else null
        }
        if (written.isEmpty()) throw UndoRefused("Не вернуть: операцию с тех пор изменили")
    }

    private suspend fun deleteUnused(id: PayeeId) {
        try {
            payees.delete(id)
        } catch (_: DomainException) {
            // Another operation took this payee meanwhile, or it is deleted already.
        }
    }

    private fun textOf(edit: FieldEdit, previous: Operation, references: References): String = when (edit) {
        is FieldEdit.SetCategory -> "Категория: ${references.categories.firstOrNull { it.id == edit.id }?.name ?: references.noneTitle(previous)}"
        is FieldEdit.SetPayee -> references.payees.firstOrNull { it.id == edit.id }?.let { "Получатель: ${it.name}" } ?: "Получатель убран"
        is FieldEdit.SetComment -> if (edit.text == null) "Комментарий убран" else "Комментарий изменён"
        is FieldEdit.SetAmount -> references.accounts[previous.details.primaryAccountId()]
            ?.let { "Сумма: ${formatAmount(Money(edit.minor, it.currency), AmountSign.None)}" } ?: "Сумма изменена"
        is FieldEdit.SetDate -> "Дата: ${RuDates.dayMonthShort(edit.date, references.today)}"
        is FieldEdit.SetAccount -> "Счёт: ${references.accounts[edit.id]?.name.orEmpty()}"
        is FieldEdit.SetTag -> if (edit.on) "Метка добавлена" else "Метка снята"
    }

    /** «Вернули: SAS, 4 100 ֏ → 3 100 ֏»: which operation, since it may be out of sight, and what it holds again. */
    private fun undoneText(edit: FieldEdit, previous: Operation, references: References): String {
        val title = previous.details.payeeId()?.let { id -> references.payees.firstOrNull { it.id == id }?.name }
            ?: references.categoryName(previous.details.categoryId(), previous)
        fun value(of: FieldEdit): String? = when (of) {
            is FieldEdit.SetCategory -> references.categoryName(of.id, previous)
            is FieldEdit.SetPayee -> of.id?.let { id -> references.payees.firstOrNull { it.id == id }?.name } ?: "без получателя"
            is FieldEdit.SetAmount -> references.accounts[previous.details.primaryAccountId()]
                ?.let { formatAmount(Money(of.minor, it.currency), AmountSign.None) }
            is FieldEdit.SetDate -> RuDates.dayMonthShort(of.date, references.today)
            is FieldEdit.SetAccount -> references.accounts[of.id]?.name
            is FieldEdit.SetComment, is FieldEdit.SetTag -> null
        }
        val now = value(edit)
        val back = value(previous.current(edit))
        return if (now == null || back == null) "Отменено · ${textOf(edit, previous, references)}, $title" else "Вернули: $title, $now → $back"
    }

    /** «Вернули: SAS, 3 100 ֏» of a whole operation; `null` when its names cannot be read. */
    private suspend fun undoneText(operation: Operation): String? = try {
        val references = references(operation.id, FieldEdit.SetComment(null))
        val title = operation.details.payeeId()?.let { id -> references.payees.firstOrNull { it.id == id }?.name }
            ?: references.categoryName(operation.details.categoryId(), operation)
        val amount = operation.details.primaryMinor()
        val currency = references.accounts[operation.details.primaryAccountId()]?.currency
        val text = if (currency == null) null else formatAmount(Money(amount, currency), AmountSign.None)
        "Вернули: " + listOfNotNull(title, text).joinToString(", ")
    } catch (error: CancellationException) {
        throw error
    } catch (_: Throwable) {
        null
    }

    private companion object {
        const val GONE = "Операции больше нет"
        const val ALREADY_POSTED = "Уже проведена"
    }
}

internal const val FAILED = "Не удалось сохранить"
internal const val PAYEE_GONE = "Получатель удалён или объединён с другим"
internal const val ACCOUNT_GONE = "Счёт удалён"
internal const val CATEGORY_GONE = "Категория удалена"
internal const val TAG_GONE = "Метка удалена"
internal const val TAG_DROPPED = "$TAG_GONE и снята с операции — сохраните ещё раз"

/** Which of the things an operation refers to is gone; `null` — the operation or the rule itself. */
internal fun goneText(error: DomainException.NotFound): String? = when (error) {
    is DomainException.PayeeGone -> PAYEE_GONE
    is DomainException.AccountGone -> ACCOUNT_GONE
    is DomainException.CategoryGone -> CATEGORY_GONE
    is DomainException.TagGone -> TAG_GONE
    else -> null
}

internal const val EDIT_NOT_FOUND = "Счёт, категория или метка были удалены"
internal const val POST_NOT_FOUND = "Правило, счёт или категория были удалены"
internal const val CATEGORY_UNSUITABLE = "Эта категория операции не подходит"
internal const val ACCOUNT_UNSUITABLE = "Этот счёт операции не подходит"
internal const val FUTURE_DATE = "Дату позже сегодняшней ставят в форме"
