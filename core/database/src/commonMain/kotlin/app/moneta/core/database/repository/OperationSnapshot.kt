package app.moneta.core.database.repository

import app.moneta.core.database.SelectWithTags
import app.moneta.core.database.internal.toUuid
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.tag.TagId
import app.moneta.core.database.Operation as OperationRow

/** All live operations in the order of the feed, as they were at [cursor] of the journal. */
internal class OperationSnapshot(private val entries: List<Entry>, val cursor: Long) {
    val operations: List<Operation> = entries.map { it.operation }

    /** The same snapshot with the rows of [ids] replaced by [fresh]: an id without a fresh row is no longer live. */
    fun with(ids: Set<String>, fresh: List<Entry>, cursor: Long): OperationSnapshot {
        val added = fresh.sortedWith(FEED_ORDER)
        val merged = ArrayList<Entry>(entries.size + added.size)
        var next = 0
        for (entry in entries) {
            if (entry.id in ids) continue
            while (next < added.size && FEED_ORDER.compare(added[next], entry) < 0) merged += added[next++]
            merged += entry
        }
        while (next < added.size) merged += added[next++]
        return OperationSnapshot(merged, cursor)
    }

    class Entry(val id: String, val date: Long, val createdAt: Long, val operation: Operation)

    private companion object {
        // The same order as in `selectFiltered`.
        val FEED_ORDER = compareByDescending<Entry> { it.date }.thenByDescending { it.createdAt }.thenByDescending { it.id }
    }
}

internal fun OperationRow.toEntry(tagIds: Set<TagId>) = OperationSnapshot.Entry(id, date, created_at, toDomain(tagIds))

internal fun SelectWithTags.toEntry(): OperationSnapshot.Entry = OperationRow(
    id, kind, date, outcome_account_id, outcome_amount, income_account_id, income_amount, category_id, payee_id, comment,
    recurring_operation_id, original_payee, external_source, external_id, created_at, updated_at, deleted_at, author_id,
    original_amount, original_currency, conversion_source, reconciled,
).toEntry(tag_ids.split(',').filter { it.isNotEmpty() }.mapTo(mutableSetOf()) { TagId(it.toUuid()) })
