package app.moneta.feature.operations.table

import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.designsystem.undo.UndoRefused
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.Tag
import app.moneta.feature.operations.entry.logic.postDate
import app.moneta.feature.operations.picker.NO_CATEGORY_TITLE
import app.moneta.feature.operations.table.logic.BulkContext
import app.moneta.feature.operations.table.logic.BulkOutcome
import app.moneta.feature.operations.table.logic.BulkRules
import app.moneta.feature.operations.table.logic.BulkSkip
import app.moneta.feature.operations.table.logic.EditAccess
import app.moneta.feature.operations.table.logic.EditField
import app.moneta.feature.operations.table.logic.EditRules
import app.moneta.feature.operations.table.logic.FieldEdit
import app.moneta.feature.operations.table.logic.PostSkip
import app.moneta.feature.operations.table.logic.PostWay
import app.moneta.feature.operations.table.logic.current
import app.moneta.feature.operations.table.logic.join
import app.moneta.feature.operations.table.logic.postInput
import app.moneta.feature.operations.table.logic.with
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlin.coroutines.cancellation.CancellationException

/**
 * Actions on several rows of the table at once: one write and one undo step each. Shares [turns] with the edits of one
 * operation. [tell] shows a message that has nothing to take back.
 */
internal class BulkEdits(
    private val operations: OperationRepository,
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val tags: TagRepository,
    private val goals: SavingsGoalRepository,
    private val recurring: RecurringOperationRepository,
    private val today: TodaySource,
    private val turns: UndoTurns,
    private val tell: (String) -> Unit,
) {

    /**
     * The category, account, date or a tag of [ids]; [planned] rows are selected too and cannot take it.
     * [uncategorized] and [incomeOnly] are what the user saw when choosing, everything else is read anew.
     */
    fun apply(ids: Set<OperationId>, planned: Int, edit: FieldEdit, uncategorized: Set<OperationId>, incomeOnly: Boolean): Job = launch {
        val references = references()
        val context = references.context(uncategorized, incomeOnly)
        val refusal = references.refusal(edit)
        if (refusal != null) {
            tell(refusal)
            return@launch
        }
        val skipped = mutableMapOf<BulkSkip, Int>()
        var same = 0
        var found = 0
        val previous = operations.change(ids) { fresh ->
            found++
            if (fresh.current(edit) == edit) {
                same++
                null
            } else {
                val reason = BulkRules.skip(fresh, edit, context)
                if (reason == null) {
                    fresh.with(edit)
                } else {
                    skipped[reason] = (skipped[reason] ?: 0) + 1
                    null
                }
            }
        }
        if (found < ids.size) skipped[BulkSkip.Gone] = ids.size - found
        if (planned > 0) skipped[BulkSkip.Planned] = planned
        val text = references.text(edit, BulkOutcome(ids.size + planned, previous.size, same, skipped))
        if (previous.isEmpty()) {
            tell(text)
        } else {
            turns.record(text) { takeBack(edit, previous) }
        }
    }

    /** [release] — the operations are not going away after all: nothing is deleted, or the deletion is taken back. */
    fun delete(ids: Set<OperationId>, planned: Int, release: () -> Unit = {}): Job = launch(failed = "Не удалось удалить") {
        var removed = false
        try {
            val deleted = operations.deleteAll(ids)
            removed = deleted.isNotEmpty()
            val skipped = mapOf(BulkSkip.Gone to ids.size - deleted.size, BulkSkip.Planned to planned)
            val text = BulkOutcome(ids.size + planned, deleted.size, same = 0, skipped).deletedText()
            if (deleted.isEmpty()) {
                tell(text)
            } else {
                turns.record(text) {
                    val restored = operations.restoreAll(deleted)
                    release()
                    refuseIfNotAll(restored.size, deleted.size, "изменились")
                }
            }
        } finally {
            if (!removed) release()
        }
    }

    /**
     * «Провести все»: the payments of [keys] that are due this month and need no choice; the rest is left and counted.
     * One write each, so a failure in the middle keeps what is posted, with its undo step. [release] gets the payments
     * that stay waiting: those not posted, and the posted ones taken back.
     */
    fun post(keys: List<OccurrenceKey>, release: (List<OccurrenceKey>) -> Unit = {}): Job = launch(notFound = POST_NOT_FOUND) {
        val day = today.observeToday().first()
        val accountList = accounts.observeAccounts(includeArchived = true).first()
        val goalAccounts = goals.observeGoals().first().filter { it.closedAt == null }.mapTo(mutableSetOf()) { it.accountId }
        val posted = mutableMapOf<OperationId, OperationInput>()
        val done = mutableListOf<OccurrenceKey>()
        val left = mutableMapOf<PostSkip, Int>()
        fun leave(reason: PostSkip) {
            left[reason] = (left[reason] ?: 0) + 1
        }
        try {
            keys.sortedBy { it.date }.forEach { key ->
                val rule = recurring.observeRecurringOperation(key.recurringOperationId).first()
                if (rule == null) {
                    leave(PostSkip.Gone)
                    return@forEach
                }
                val occurrence = PlannedOccurrence(rule, key.date)
                val way = PostWay.of(occurrence, accountList, day, goalAccounts)
                val skip = PostSkip.of(occurrence, way, day)
                val date = postDate(rule, key.date, day)
                val input = if (skip == null) postInput(rule, date, accountList) else null
                if (skip != null) {
                    leave(skip)
                } else if (input == null || date > day) {
                    leave(PostSkip.NeedsForm)
                } else {
                    try {
                        posted[recurring.post(key.recurringOperationId, key.date, input)] = input
                        done += key
                    } catch (_: DomainException.Conflict) {
                        leave(PostSkip.Posted)
                    } catch (_: DomainException.NotFound) {
                        leave(PostSkip.Gone)
                    }
                }
            }
        } finally {
            val unreached = keys.size - posted.size - left.values.sum()
            if (unreached > 0) left[PostSkip.Failed] = unreached
            val text = postedText(posted.size, keys.size, left)
            if (posted.isNotEmpty()) {
                turns.record(text) {
                    try {
                        takeBackPosted(posted)
                    } finally {
                        release(done)
                    }
                }
            } else if (left.isNotEmpty()) {
                tell(text)
            }
            release(keys - done.toSet())
        }
    }

    private fun postedText(done: Int, asked: Int, left: Map<PostSkip, Int>): String {
        val reasons = PostSkip.reasons(left)
        val why = if (reasons.isEmpty()) null else join(*reasons.toTypedArray())
        return when (done) {
            asked -> "Проведено: $done ${ruPlural(done, "платёж", "платежа", "платежей")}"
            0 -> {
                val hint = if (left.keys == setOf(PostSkip.PastMonth)) ": проведите по одному, там спросим дату" else ""
                join("Ничего не проведено", why) + hint
            }
            else -> join("Проведено $done из $asked", why)
        }
    }

    private suspend fun takeBackPosted(posted: Map<OperationId, OperationInput>) {
        val deleted = operations.deleteAll(posted.keys) { it.toInput() == posted[it.id] && !it.reconciled }
        refuseIfNotAll(deleted.size, posted.size, "изменили")
    }

    /** Only the field of [edit], and only where it still holds what we wrote and may go back. */
    private suspend fun takeBack(edit: FieldEdit, previous: List<Operation>) {
        val references = references()
        val before = previous.associateBy { it.id }
        val written = operations.change(before.keys) { fresh ->
            val value = before.getValue(fresh.id).current(edit)
            val access = EditRules.access(fresh, edit.field, references.accounts, references.today, fresh.id in references.goalOperations)
            if (fresh.current(edit) == edit && access == EditAccess.Allowed && references.alive(value)) fresh.with(value) else null
        }
        refuseIfNotAll(written.size, previous.size, "изменили")
    }

    /** A step partly taken back is over; one that took nothing back stays. */
    private fun refuseIfNotAll(returned: Int, asked: Int, what: String) {
        if (returned == asked) return
        if (returned == 0) throw UndoRefused("Не вернуть: операции с тех пор $what")
        throw UndoRefused("Возвращено не всё: $returned из $asked, остальные с тех пор $what", partial = true)
    }

    /** Read before the transaction: nothing can be waited for inside it. */
    private class References(
        val accounts: Map<AccountId, Account>,
        val categories: List<Category>,
        val tags: List<Tag>,
        val goalOperations: Set<OperationId>,
        val today: LocalDate,
    ) {
        fun context(uncategorized: Set<OperationId>, incomeOnly: Boolean) =
            BulkContext(accounts, categories.associateBy { it.id }, uncategorized, goalOperations, today, incomeOnly)

        /** Why [edit] is off for every operation. */
        fun refusal(edit: FieldEdit): String? = when (edit) {
            is FieldEdit.SetCategory -> edit.id?.let { id ->
                val category = categories.firstOrNull { it.id == id }
                when {
                    category == null -> EDIT_NOT_FOUND
                    category.archived || category.isSystem -> CATEGORY_UNSUITABLE
                    else -> null
                }
            }
            is FieldEdit.SetAccount -> {
                val account = accounts[edit.id]
                when {
                    account == null -> EDIT_NOT_FOUND
                    account.archived -> ACCOUNT_UNSUITABLE
                    else -> null
                }
            }
            is FieldEdit.SetDate -> if (edit.date > today) FUTURE_DATE else null
            is FieldEdit.SetTag -> null
            is FieldEdit.SetPayee, is FieldEdit.SetComment, is FieldEdit.SetAmount -> error("Not an edit of several operations: $edit")
        }

        fun alive(value: FieldEdit): Boolean = when (value) {
            is FieldEdit.SetCategory -> value.id == null || categories.any { it.id == value.id }
            is FieldEdit.SetAccount -> value.id in accounts
            is FieldEdit.SetTag -> !value.on || tags.any { it.id == value.id }
            else -> true
        }

        fun text(edit: FieldEdit, outcome: BulkOutcome): String = when (edit) {
            is FieldEdit.SetCategory -> outcome.text(categories.firstOrNull { it.id == edit.id }?.name ?: NO_CATEGORY_TITLE)
            is FieldEdit.SetAccount -> {
                val name = accounts[edit.id]?.name.orEmpty()
                outcome.text("Счёт: $name", "у всех уже „$name“")
            }
            is FieldEdit.SetDate -> {
                val date = RuDates.dayMonthShort(edit.date, today)
                outcome.text("Дата: $date", "у всех уже „$date“")
            }
            is FieldEdit.SetTag -> {
                val name = tags.firstOrNull { it.id == edit.id }?.name.orEmpty()
                if (edit.on) {
                    outcome.text("Метка „$name“", "у всех уже метка „$name“")
                } else {
                    outcome.text("Метка „$name“ снята", "ни у кого нет метки „$name“")
                }
            }
            is FieldEdit.SetPayee, is FieldEdit.SetComment, is FieldEdit.SetAmount -> error("Not an edit of several operations: $edit")
        }
    }

    private suspend fun references() = References(
        accounts = accounts.observeAccounts(includeArchived = true).first().associateBy { it.id },
        categories = categories.observeCategories(includeArchived = true).first(),
        tags = tags.observeTags(includeArchived = true).first(),
        goalOperations = goals.observeMoves().first().mapNotNullTo(mutableSetOf()) { it.operationId },
        today = today.observeToday().first(),
    )

    private fun launch(notFound: String = EDIT_NOT_FOUND, failed: String = FAILED, block: suspend () -> Unit): Job = turns.launchWrite {
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            // Throwable: a failure in the browser's database is not an Exception.
            tell(if (error is DomainException.NotFound) notFound else failed)
        }
    }
}
