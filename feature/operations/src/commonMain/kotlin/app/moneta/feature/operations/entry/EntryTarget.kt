package app.moneta.feature.operations.entry

import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate

/** What the entry screen works on. */
internal sealed interface EntryTarget {
    /** A new operation. */
    data object New : EntryTarget

    /** Editing, and deleting, an existing operation. */
    data class Edit(val id: OperationId) : EntryTarget

    /** «Провести»: the occurrence of a recurring rule planned for [occurrenceDate]. */
    data class Post(val recurringId: RecurringOperationId, val occurrenceDate: LocalDate) : EntryTarget
}
