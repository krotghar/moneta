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
    /** The card of a saved (or future) operation: its fields are changed one by one. */
    data class Operation(val id: OperationId) : FeedDetail

    /** The entry form of that operation, for what the card and the table cannot change. */
    data class Edit(val id: OperationId) : FeedDetail

    /** A new operation: «Новая операция» of the side panel or of the placeholder. */
    data object New : FeedDetail

    /** The entry form with what was typed in the entry line, for what the line cannot hold. */
    data object Drafted : FeedDetail

    /** A new debt with what was typed in the entry line. */
    data object Debt : FeedDetail

    /** An occurrence of a recurring rule: what its sheet shows on a phone. */
    data class Planned(val key: OccurrenceKey) : FeedDetail

    /** «Провести» of an occurrence; [editPlanned] — «Изменить» of the occurrence, which stays planned. */
    data class Post(val key: OccurrenceKey, val editPlanned: Boolean) : FeedDetail

    fun encode(): String = when (this) {
        is Operation -> "$OPERATION:${id.value}"
        is Edit -> "$FORM:${id.value}"
        New -> NEW
        Drafted -> DRAFTED
        Debt -> DEBT
        is Planned -> "$PLANNED:${key.recurringOperationId.value}:${key.date}"
        is Post -> "${if (editPlanned) EDIT else POST}:${key.recurringOperationId.value}:${key.date}"
    }

    companion object {
        private const val OPERATION = "op"
        private const val FORM = "form"
        private const val NEW = "new"
        private const val DRAFTED = "drafted"
        private const val DEBT = "debt"
        private const val PLANNED = "planned"
        private const val POST = "post"
        private const val EDIT = "edit"

        /** The detail of [text] made by [encode]; `null` for anything else. */
        fun decode(text: String?): FeedDetail? = runCatching {
            val parts = text?.split(':') ?: return null
            when (parts.first()) {
                NEW -> New.takeIf { parts.size == 1 }
                DRAFTED -> Drafted.takeIf { parts.size == 1 }
                DEBT -> Debt.takeIf { parts.size == 1 }
                OPERATION -> Operation(OperationId(Uuid.parse(parts[1]))).takeIf { parts.size == 2 }
                FORM -> Edit(OperationId(Uuid.parse(parts[1]))).takeIf { parts.size == 2 }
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

/** The card holds the entry form, which is wider than the cards. */
internal val FeedDetail?.isForm: Boolean
    get() = when (this) {
        is FeedDetail.Edit, FeedDetail.New, FeedDetail.Drafted, FeedDetail.Debt, is FeedDetail.Post -> true
        null, is FeedDetail.Operation, is FeedDetail.Planned -> false
    }

/** What the column shows once [id] is deleted from the list: the card or the form of that operation closes. */
internal fun FeedDetail?.afterDelete(id: OperationId): FeedDetail? = takeUnless { (it is FeedDetail.Operation && it.id == id) || (it is FeedDetail.Edit && it.id == id) }
