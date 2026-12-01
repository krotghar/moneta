package app.moneytracker.feature.operations.entry

import app.moneytracker.core.designsystem.component.AmountFieldKind
import app.moneytracker.core.designsystem.component.CategoryPickerItem
import app.moneytracker.core.designsystem.component.TagLabel
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.feature.operations.entry.logic.AmountSlot
import app.moneytracker.feature.operations.entry.logic.CategoryMode
import app.moneytracker.feature.operations.entry.logic.EntryKind
import kotlinx.datetime.LocalDate

internal data class AccountChipUi(val id: AccountId, val name: String, val icon: String, val selected: Boolean)

internal data class AmountFieldUi(
    val label: String,
    val labelEnd: String?,
    val value: String,
    val currency: String,
    val kind: AmountFieldKind,
)

internal sealed interface EntryUiState {
    data object Loading : EntryUiState

    data object NotFound : EntryUiState

    /** A debt: the screen can only delete it. */
    data object Unsupported : EntryUiState

    data class Ready(
        val isEdit: Boolean,
        val title: String,
        val date: LocalDate,
        val dateChip: String,
        val kind: EntryKind,
        val kindIndex: Int,
        val isFx: Boolean,
        val from: AmountFieldUi,
        /** Second field, only for a transfer between currencies. */
        val to: AmountFieldUi?,
        val focused: AmountSlot,
        /** The keypad is shown (a new operation: at once, an edit: after a touch on the amount). */
        val keypadVisible: Boolean,
        /** Accounts of the «Откуда» row (the only row of an expense or an income). */
        val fromAccounts: List<AccountChipUi>,
        val toAccounts: List<AccountChipUi>,
        val fromAccountName: String,
        val toAccountName: String,
        val rateText: String?,
        val dayHint: String?,
        val categoryMode: CategoryMode,
        val categoryItems: List<CategoryPickerItem>,
        val selectedCategoryKey: String?,
        val selectedCategoryId: CategoryId?,
        val refundNote: String?,
        val showPayee: Boolean,
        val payeeName: String,
        val hasPayee: Boolean,
        val showTags: Boolean,
        val tagIds: Set<TagId>,
        val tagLabels: List<TagLabel>,
        val comment: String,
    ) : EntryUiState
}
