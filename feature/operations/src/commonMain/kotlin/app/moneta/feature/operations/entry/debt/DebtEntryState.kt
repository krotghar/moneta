package app.moneta.feature.operations.entry.debt

import app.moneta.core.designsystem.component.CategoryPickerItem
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.feature.operations.entry.AccountChipUi
import app.moneta.feature.operations.entry.AmountFieldUi
import kotlinx.datetime.LocalDate

/** What the debt screen works on. */
internal sealed interface DebtEntryTarget {
    /** A new debt operation; [payeeId] and [kind] come from the card of a person. */
    data class New(val payeeId: PayeeId? = null, val kind: DebtEntryKind? = null) : DebtEntryTarget

    /** Editing, and deleting, an existing debt operation. */
    data class Edit(val id: OperationId) : DebtEntryTarget

    /** «Провести»: the occurrence of a debt rule planned for [occurrenceDate]. */
    data class Post(val recurringId: RecurringOperationId, val occurrenceDate: LocalDate, val editPlanned: Boolean = false) : DebtEntryTarget
}

/** What «Провести» adds to the debt screen. */
internal data class DebtPostUi(
    /** «по плану 28 ноября, не проведена». */
    val planText: String,
    /** The switch «Новая сумма для следующих» is shown only while the typed amount differs from the rule's. */
    val switchVisible: Boolean,
    val switchOn: Boolean,
    val switchSubtitle: String,
)

internal data class PersonChipUi(val id: PayeeId, val name: String, val selected: Boolean)

/** The line under the amount of a phone: at the left and, if anything, at the right. */
internal data class DebtFooter(val start: String, val end: String? = null)

/** «Из какого конверта» of a given debt on a budget account. */
internal data class DebtEnvelopeUi(
    val items: List<CategoryPickerItem>,
    val selectedKey: String,
    val selectedId: CategoryId?,
)

internal sealed interface DebtEntryUiState {
    data object Loading : DebtEntryUiState

    data object NotFound : DebtEntryUiState

    data class Ready(
        val isEdit: Boolean,
        val date: LocalDate,
        val dateChip: String,
        /** The last day the calendar offers; `null` — any. */
        val lastDay: LocalDate? = null,
        val segments: List<String>,
        val segmentIndex: Int,
        val people: List<PersonChipUi>,
        /** The name typed in the «Новый» dialog; it is the selected person while set. */
        val newPerson: String?,
        val amount: AmountFieldUi,
        /** The saldo the typed amount leads to. */
        val hint: String?,
        /** What stands now and what it becomes, for a phone. */
        val footer: DebtFooter? = null,
        /** A return in another currency than the debt leaves the debt open. */
        val otherCurrencyNote: String? = null,
        val accounts: List<AccountChipUi>,
        val showMoreAccounts: Boolean,
        /** `null` — the debt does not touch an envelope (a received one, or an off-budget account). */
        val envelope: DebtEnvelopeUi?,
        /** «Придёт в «Свободные для распределения»» for a received debt on a budget account. */
        val freeNote: String?,
        val keypadVisible: Boolean,
        val comment: String = "",
        /** The debt is dated after today: it will wait for «Провести» (7.6). */
        val futureNote: String? = null,
        /** «Провести» mode; `null` otherwise. The person, the direction and the account are the rule's own. */
        val post: DebtPostUi? = null,
        /** When the edited debt was recorded. */
        val recorded: String? = null,
    ) : DebtEntryUiState
}
