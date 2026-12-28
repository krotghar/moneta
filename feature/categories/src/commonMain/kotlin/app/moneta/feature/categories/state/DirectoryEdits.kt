package app.moneta.feature.categories.state

import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.designsystem.undo.UndoRefused
import app.moneta.core.designsystem.undo.undoOnlyIf
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.EnvelopeRelease
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.payee.PayeeMerge
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import app.moneta.feature.categories.logic.CategoryMessages
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow

private const val CHANGED_SINCE = "Не вернуть: с тех пор изменили"

/**
 * The edits of the wide sections of categories, tags and payees: each is written and then recorded in [UndoHistory].
 * Taking one back restores only what still holds the value written by it. Errors of the edit itself are thrown to the
 * caller; an undo refuses with [UndoRefused]. [notices] is what a merge has to say beside its step.
 */
class DirectoryEdits(
    private val categories: CategoryRepository,
    private val tags: TagRepository,
    private val payees: PayeeRepository,
    private val undo: UndoHistory,
    private val release: EnvelopeRelease = EnvelopeRelease.None,
) {
    private val noticeChannel = Channel<String>(Channel.BUFFERED)
    val notices: Flow<String> = noticeChannel.receiveAsFlow()

    suspend fun createCategory(input: CategoryInput): CategoryId {
        val id = categories.create(input)
        undo.record("Категория создана", "Отменено · Создана категория «${input.name}»") { categories.delete(id) }
        return id
    }

    /** [before] is what was read just before writing [after]. */
    suspend fun updateCategory(id: CategoryId, before: CategoryInput, after: CategoryInput) {
        if (before == after) return
        categories.update(id, after)
        undo.record("Категория изменена", "Вернули: категория «${before.name}»") {
            val now = (category(id) ?: throw UndoRefused(CHANGED_SINCE)).toInput()
            val back = CategoryInput(
                parentId = reverted(now.parentId, before.parentId, after.parentId),
                name = reverted(now.name, before.name, after.name),
                kind = reverted(now.kind, before.kind, after.kind),
                archived = reverted(now.archived, before.archived, after.archived),
                color = reverted(now.color, before.color, after.color),
                icon = reverted(now.icon, before.icon, after.icon),
            )
            undoOnlyIf(back != now) { CHANGED_SINCE }
            categories.update(id, back, putBack = true)
        }
    }

    /** `false` when the envelope money could not be returned: nothing is archived. No undo: the money stays moved. */
    suspend fun archiveCategory(id: CategoryId): Boolean {
        val stored = category(id) ?: return true
        if (stored.archived) return true
        try {
            release.releaseToFree(id)
        } catch (error: DomainException) {
            return false
        }
        // Deleted by another device, it was kept only by its money: with that gone there is nothing to archive.
        if (category(id) == null) return true
        categories.update(id, stored.toInput().copy(archived = true))
        return true
    }

    suspend fun unarchiveCategory(id: CategoryId) {
        val stored = category(id)?.toInput() ?: return
        updateCategory(id, stored, stored.copy(archived = false))
    }

    suspend fun deleteCategory(id: CategoryId) {
        val name = category(id)?.name.orEmpty()
        categories.delete(id)
        undo.record("Категория удалена", "Вернули: категория «$name»") { refusingTaken { categories.restore(id) } }
    }

    suspend fun createTag(name: String): TagId {
        val id = tags.create(TagInput(name, archived = false))
        undo.record("Метка создана", "Отменено · Создана метка «$name»") { tags.delete(id) }
        return id
    }

    suspend fun renameTag(id: TagId, name: String) {
        val stored = tag(id) ?: throw DomainException.NotFound("tag", id.value.toString())
        if (stored.name == name) return
        tags.update(id, TagInput(name, stored.archived))
        undo.record("Метка изменена", "Вернули: метка «${stored.name}»") {
            val now = tag(id)
            if (now?.name != name) throw UndoRefused(CHANGED_SINCE)
            tags.update(id, TagInput(stored.name, now.archived))
        }
    }

    suspend fun setTagHidden(id: TagId, hidden: Boolean) {
        val stored = tag(id) ?: return
        if (stored.archived == hidden) return
        tags.update(id, TagInput(stored.name, hidden))
        undo.record(if (hidden) "Метка скрыта" else "Метка изменена", "Метка «${stored.name}» снова ${if (hidden) "видна" else "скрыта"}") {
            val now = tag(id)
            if (now?.archived != hidden) throw UndoRefused(CHANGED_SINCE)
            tags.update(id, TagInput(now.name, !hidden))
        }
    }

    suspend fun deleteTag(id: TagId) {
        val name = tag(id)?.name.orEmpty()
        tags.delete(id)
        undo.record("Метка удалена", "Вернули: метка «$name»") { refusingTaken { tags.restore(id) } }
    }

    suspend fun renamePayee(id: PayeeId, name: String) {
        val before = payeeName(id) ?: throw DomainException.NotFound("payee", id.value.toString())
        if (before == name) return
        payees.rename(id, name)
        undo.record("Получатель переименован", "Вернули: $name → $before") {
            undoOnlyIf(payeeName(id) == name) { CHANGED_SINCE }
            payees.rename(id, before)
        }
    }

    suspend fun deletePayee(id: PayeeId) {
        val name = payeeName(id).orEmpty()
        payees.delete(id)
        undo.record("Получатель удалён", "Вернули: получатель «$name»") { refusingTaken { payees.restore(id) } }
    }

    /**
     * Merges [from] one by one into [into] as one step of the history. A failure after the first one leaves a step with
     * the merged ones and a notice; a failure of the first one is thrown.
     */
    suspend fun mergePayees(from: List<PayeeId>, into: PayeeId) {
        val name = payeeName(into) ?: throw DomainException.NotFound("payee", into.value.toString())
        val done = mutableListOf<PayeeMerge>()
        try {
            from.forEach { done += payees.merge(it, into) }
        } catch (error: DomainException) {
            if (done.isEmpty()) throw error
            noticeChannel.trySend(PARTLY_MERGED)
        } finally {
            if (done.isNotEmpty()) undo.record("Объединено в «$name»") { unmerge(done) }
        }
    }

    /**
     * Each merge is taken back by its own write, so one that fails does not stop the others. Nothing taken back leaves
     * the step in the history, to be tried again once the name is free.
     */
    private suspend fun unmerge(done: List<PayeeMerge>) {
        var returned = 0
        var skipped = 0
        val taken = mutableListOf<String>()
        var failure: DomainException? = null
        done.asReversed().forEach { merge ->
            try {
                skipped += payees.unmerge(merge).skipped
                returned++
            } catch (error: DomainException.NameTaken) {
                taken += error.name
            } catch (error: DomainException) {
                failure = error
            }
        }
        val names = taken.joinToString { "«$it»" } + " уже есть"
        if (returned == 0) {
            if (taken.isNotEmpty()) throw UndoRefused("Не вернуть: $names")
            failure?.let { throw it }
        }
        val missed = listOfNotNull(
            names.takeIf { taken.isNotEmpty() },
            failure?.let(CategoryMessages::mergePayee),
            "у $skipped получатель с тех пор изменён".takeIf { skipped > 0 },
        )
        if (missed.isNotEmpty()) throw UndoRefused("Возвращено не всё: ${missed.joinToString("; ")}", partial = true)
    }

    private suspend fun refusingTaken(action: suspend () -> Unit) {
        try {
            action()
        } catch (error: DomainException.NameTaken) {
            throw UndoRefused(CategoryMessages.nameTaken(error.name))
        }
    }

    private fun <T> reverted(now: T, before: T, after: T): T = if (now == after) before else now

    private suspend fun category(id: CategoryId): Category? = categories.observeCategory(id).first()

    private suspend fun tag(id: TagId): Tag? = tags.observeTags(includeArchived = true).first().firstOrNull { it.id == id }

    private suspend fun payeeName(id: PayeeId): String? = payees.observePayees().first().firstOrNull { it.id == id }?.name

    private companion object {
        const val PARTLY_MERGED = "Объединены не все"
    }
}

internal fun Category.toInput(): CategoryInput = CategoryInput(parentId, name, kind, archived, color, icon)
