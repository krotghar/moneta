package app.moneytracker.feature.operations.entry

import app.moneytracker.core.designsystem.component.AmountFieldKind
import app.moneytracker.core.designsystem.component.CategoryPickerItem
import app.moneytracker.core.designsystem.component.TagLabel
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.feature.operations.entry.logic.AmountSlot
import app.moneytracker.feature.operations.entry.logic.CategoryMode
import app.moneytracker.feature.operations.entry.logic.CurrencySheetRow
import app.moneytracker.feature.operations.entry.logic.EntryKind
import app.moneytracker.feature.operations.entry.logic.SourceLine
import kotlinx.datetime.LocalDate

internal data class AccountChipUi(val id: AccountId, val name: String, val icon: String, val selected: Boolean)

internal data class AmountFieldUi(
    val label: String,
    val labelEnd: String?,
    val value: String,
    val currency: String,
    val kind: AmountFieldKind,
)

/** The currency of the purchase chosen on the amount field of a card: [label] is «$ USD». */
internal data class CurrencyChipUi(val label: String)

/** An expense or an income in a currency other than the account's: the amount on the receipt and on the account. */
internal data class ForeignAmountUi(
    val original: AmountFieldUi,
    val account: AmountFieldUi,
    /** `null` while there is nothing to explain: no original amount typed yet. */
    val source: SourceLine?,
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
        /** The row of accounts shows only budget ones: the «Ещё» chip opens the rest. */
        val showMoreAccounts: Boolean = false,
        /** The chip of the purchase currency on the amount field; `null` — a static account currency. */
        val currencyChip: CurrencyChipUi? = null,
        val foreign: ForeignAmountUi? = null,
        val currencySheet: List<CurrencySheetRow> = emptyList(),
    ) : EntryUiState
}
