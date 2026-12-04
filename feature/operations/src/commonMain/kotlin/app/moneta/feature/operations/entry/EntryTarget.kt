package app.moneta.feature.operations.entry

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.feature.operations.entry.logic.EntryKind
import kotlinx.datetime.LocalDate

/** What the entry screen works on. */
internal sealed interface EntryTarget {
    /** A new operation. */
    data object New : EntryTarget

    /**
     * A new operation that starts on [kind], as if picked in the kind switch (the app shortcuts); [accountId]
     * preselects the account (the «Счёт» widget).
     */
    data class NewOfKind(val kind: EntryKind, val accountId: AccountId? = null) : EntryTarget

    /** Editing, and deleting, an existing operation. */
    data class Edit(val id: OperationId) : EntryTarget

    /** «Провести»: the occurrence of a recurring rule planned for [occurrenceDate]. */
    data class Post(val recurringId: RecurringOperationId, val occurrenceDate: LocalDate) : EntryTarget

    /**
     * A new operation filled from a bank statement row. [amountMinor] is in the currency of [accountId]; [original] is
     * the purchase amount when the currency differs.
     */
    data class Prefilled(
        val accountId: AccountId,
        val kind: EntryKind,
        val amountMinor: Long,
        val date: LocalDate,
        val comment: String?,
        val original: Money?,
    ) : EntryTarget
}
