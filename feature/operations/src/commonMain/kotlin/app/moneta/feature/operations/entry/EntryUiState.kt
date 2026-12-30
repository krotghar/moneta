package app.moneta.feature.operations.entry

import app.moneta.core.designsystem.component.AmountFieldKind
import app.moneta.core.designsystem.component.CategoryPickerItem
import app.moneta.core.designsystem.component.TagLabel
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.feature.operations.entry.debt.DebtEntryTarget
import app.moneta.core.model.tag.TagId
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.CurrencySheetRow
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.entry.logic.EnvelopeLineUi
import app.moneta.feature.operations.entry.logic.EnvelopeSlot
import app.moneta.feature.operations.entry.logic.EnvelopeSpec
import app.moneta.feature.operations.entry.logic.GoalRowUi
import app.moneta.feature.operations.entry.logic.SourceLine
import app.moneta.core.model.recurring.RecurringOperation
import kotlinx.datetime.LocalDate

/** «баланс N» as it will be after saving; [negative] — below zero. */
internal data class BalanceUi(val text: String, val negative: Boolean)

internal data class AccountChipUi(val id: AccountId, val name: String, val icon: String, val selected: Boolean)

internal data class AmountFieldUi(
    val label: String,
    val labelEnd: String?,
    val value: String,
    val currency: String,
    val kind: AmountFieldKind,
    /** [labelEnd] is a balance below zero. */
    val labelEndNegative: Boolean = false,
    /** «Больше, чем по правилу, на N» on «Провести»; `null` elsewhere. */
    val hint: String? = null,
    /** The envelope (or free money) after saving, on the field of the budget account (8.1). */
    val envelope: EnvelopeLineUi? = null,
    /** Position of the caret in [value]; `null` — after the last character. */
    val caret: Int? = null,
)

/** What «Провести» adds to the entry screen. */
internal data class PostUi(
    /** Category (or the comment of the rule) on the badge «↻ …». */
    val badge: String,
    /** «по плану 28 ноября, не проведена». */
    val planText: String,
    /** The switch «Новая сумма для следующих» is shown only while the typed amount differs from the rule's. */
    val switchVisible: Boolean,
    val switchOn: Boolean,
    val switchSubtitle: String,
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

/** The rule being posted, its planned date and the state of the switch «Новая сумма для следующих». */
internal data class PostContext(val rule: RecurringOperation, val occurrenceDate: LocalDate, val rememberAmount: Boolean)

internal sealed interface EntryUiState {
    data object Loading : EntryUiState

    data object NotFound : EntryUiState

    /** A debt: it has its own screen, [DebtEntryScreen]. */
    data class Debt(val target: DebtEntryTarget) : EntryUiState

    data class Ready(
        val isEdit: Boolean,
        val title: String,
        val date: LocalDate,
        val dateChip: String,
        /** The last day the calendar offers; `null` — any. */
        val lastDay: LocalDate? = null,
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
        /** Balances at the right of «Откуда» and «Куда» of a transfer in one currency. */
        val fromBalance: BalanceUi? = null,
        val toBalance: BalanceUi? = null,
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
        /** Under the date of a draft dated after today: it will wait for «Провести» (7.6). */
        val futureNote: String? = null,
        /** The row of accounts shows only budget ones: the «Ещё» chip opens the rest. */
        val showMoreAccounts: Boolean = false,
        /** The chip of the purchase currency on the amount field; `null` — a static account currency. */
        val currencyChip: CurrencyChipUi? = null,
        val foreign: ForeignAmountUi? = null,
        val currencySheet: List<CurrencySheetRow> = emptyList(),
        /** «Провести» mode; `null` for a new operation and for an edit. */
        val post: PostUi? = null,
        /** When the operation was recorded and, with sync, by which family member. */
        val recorded: String? = null,
        /** The envelope row before the budget is counted; [withEnvelope] puts the counted row on its field. */
        val envelopeSpec: EnvelopeSpec? = null,
        /** «В цель» / «Из цели» when the account of the operation has goals (8.7). */
        val goalRow: GoalRowUi? = null,
        /** What is left in the envelopes with the draft counted in, by the key of the grid tile. */
        val envelopes: Map<String, Money> = emptyMap(),
    ) : EntryUiState {

        fun withEnvelope(line: EnvelopeLineUi?): Ready = when (envelopeSpec?.slot) {
            null -> this
            EnvelopeSlot.From -> copy(from = from.copy(envelope = line))
            EnvelopeSlot.To -> copy(to = to?.copy(envelope = line))
            EnvelopeSlot.Account -> copy(foreign = foreign?.let { it.copy(account = it.account.copy(envelope = line)) })
        }
    }
}
