package app.moneta.core.database.internal

/**
 * A deleted account that was alive only by its operations (see `Account.sq`) would take its start balance away with the
 * last of them. So once nothing refers to it, it becomes live for good, unless the start balance is zero. Putting the
 * operation back deletes the account again, if it has not changed since; that is remembered until the app is closed.
 */
internal class KeptAccounts {
    private class Kept(val deletedAt: Long, val at: Long)

    private val kept = mutableMapOf<String, Kept>()

    /** The last step of a write, in its transaction. */
    fun settle(scope: WriteScope) = with(scope) {
        val queries = database.accountQueries
        for (id in left) {
            val row = queries.selectByIdIncludingDeleted(id).executeAsOneOrNull() ?: continue
            val deletedAt = row.deleted_at ?: continue
            if (row.start_balance == 0L || queries.countLiveReferences(id).executeAsOne() > 0) continue
            queries.restore(now, id)
            logChange(EntityType.ACCOUNT, id, ChangeType.UPDATE)
            kept[id] = Kept(deletedAt, now)
        }
        for (id in returned) {
            val before = kept[id] ?: continue
            val row = queries.selectByIdIncludingDeleted(id).executeAsOneOrNull() ?: continue
            if (row.deleted_at != null || row.updated_at != before.at) continue
            queries.softDelete(before.deletedAt, now, id)
            logChange(EntityType.ACCOUNT, id, ChangeType.DELETE)
        }
    }
}
