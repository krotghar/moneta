package app.moneta.feature.operations.feed

import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import kotlin.uuid.Uuid

/**
 * What the right column of the feed shows on a wide window. Kept as [encode]d text: it survives the recreation of the
 * screen, and it is the key of the column (another value — a fresh form with its own view models).
 */
internal sealed interface FeedDetail {
    /** The entry screen of a saved (or future) operation. */
    data class Operation(val id: OperationId) : FeedDetail

    /** A new operation: «Новая операция» of the rail or of the placeholder. */
    data object New : FeedDetail

    /** An occurrence of a recurring rule: what its sheet shows on a phone. */
    data class Planned(val key: OccurrenceKey) : FeedDetail

    /** «Провести» of an occurrence; [editPlanned] — «Изменить» of the occurrence, which stays planned. */
    data class Post(val key: OccurrenceKey, val editPlanned: Boolean) : FeedDetail

    fun encode(): String = when (this) {
        is Operation -> "$OPERATION:${id.value}"
        New -> NEW
        is Planned -> "$PLANNED:${key.recurringOperationId.value}:${key.date}"
        is Post -> "${if (editPlanned) EDIT else POST}:${key.recurringOperationId.value}:${key.date}"
    }

    companion object {
        private const val OPERATION = "op"
        private const val NEW = "new"
        private const val PLANNED = "planned"
        private const val POST = "post"
        private const val EDIT = "edit"

        /** The detail of [text] made by [encode]; `null` for anything else. */
        fun decode(text: String?): FeedDetail? = runCatching {
            val parts = text?.split(':') ?: return null
            when (parts.first()) {
                NEW -> New.takeIf { parts.size == 1 }
                OPERATION -> Operation(OperationId(Uuid.parse(parts[1]))).takeIf { parts.size == 2 }
                PLANNED, POST, EDIT -> {
                    if (parts.size != 3) return null
                    val key = OccurrenceKey(RecurringOperationId(Uuid.parse(parts[1])), LocalDate.parse(parts[2]))
                    when (parts.first()) {
                        PLANNED -> Planned(key)
                        POST -> Post(key, editPlanned = false)
                        else -> Post(key, editPlanned = true)
                    }
                }
                else -> null
            }
        }.getOrNull()
    }
}

/** What the column shows once [id] is deleted from the list: the edit of that operation closes. */
internal fun FeedDetail?.afterDelete(id: OperationId): FeedDetail? = takeUnless { it is FeedDetail.Operation && it.id == id }

/**
 * What the column shows while [expected] occurrences wait: the card of one posted or skipped (gone from them) closes;
 * a filter of the list does not matter here.
 */
internal fun FeedDetail?.afterOccurrences(expected: Set<OccurrenceKey>): FeedDetail? =
    takeUnless { it is FeedDetail.Planned && it.key !in expected }
