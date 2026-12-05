package app.moneta.sync.client.engine

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver

/**
 * Shrinks the database file after a big one-off load left many free pages (the first upload: the whole outbox is deleted after the push;
 * join and re-pull apply the inbox record by record and leave almost none).
 * Must be called outside a transaction.
 */
internal class DatabaseCompaction(
    private val driver: SqlDriver,
    private val minFreeBytes: Long,
) {

    /** Runs `VACUUM` when the free pages are big enough; returns whether it did. */
    fun compactIfNeeded(): Boolean {
        val pageSize = pragma("page_size")
        val pageCount = pragma("page_count")
        val freePages = pragma("freelist_count")
        if (freePages * pageSize < minFreeBytes || freePages * MIN_FREE_SHARE_DENOMINATOR < pageCount) return false
        driver.execute(null, "VACUUM", 0)
        try {
            driver.executeQuery(null, "PRAGMA wal_checkpoint(TRUNCATE)", { cursor -> QueryResult.Value(cursor.next().value) }, 0)
        } catch (_: Exception) {
            // The file is already compact; the checkpoint only trims the log.
        }
        return true
    }

    private fun pragma(name: String): Long = driver.executeQuery(
        null,
        "PRAGMA $name",
        { cursor -> QueryResult.Value(if (cursor.next().value) cursor.getLong(0) ?: 0L else 0L) },
        0,
    ).value

    private companion object {
        /** Free pages must make up at least 1/4 of the file. */
        const val MIN_FREE_SHARE_DENOMINATOR = 4
    }
}
