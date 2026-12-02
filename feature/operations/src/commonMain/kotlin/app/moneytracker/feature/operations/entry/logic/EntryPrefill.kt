package app.moneytracker.feature.operations.entry.logic

import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.CurrencyMinorUnits
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.rates.Prefill
import app.moneytracker.core.rates.PrefillDirection
import kotlinx.datetime.LocalDate

/** What the amount in the account currency is computed from: the same key — the same answer of the rate service. */
internal data class PrefillKey(
    val accountId: AccountId,
    val original: Money,
    val date: LocalDate,
    val direction: PrefillDirection,
) {
    companion object {
        /**
         * The key of [draft] on [account], `null` when there is nothing to compute: not an expense or income, the
         * currency is the account's, the original amount is not a positive number, or a saved operation is untouched.
         */
        fun of(draft: EntryDraft, account: Account?): PrefillKey? {
            val currency = foreignCurrency(draft, account) ?: return null
            if (draft.pristine) return null
            val value = draft.amount.evaluate(CurrencyMinorUnits.of(currency)) as? AmountResult.Value ?: return null
            val direction = if (draft.kind == EntryKind.Income) PrefillDirection.INCOME else PrefillDirection.EXPENSE
            return PrefillKey(requireNotNull(account).id, Money(value.minor, currency), draft.date, direction)
        }

        /** The purchase currency of an expense or income when it differs from the currency of [account]. */
        fun foreignCurrency(draft: EntryDraft, account: Account?): CurrencyCode? {
            if (account == null || draft.kind == EntryKind.Transfer) return null
            return draft.currency?.takeIf { it != account.currency }
        }
    }
}

internal sealed interface PrefillState {
    data object Idle : PrefillState

    sealed interface Keyed : PrefillState {
        val key: PrefillKey
    }

    data class Loading(override val key: PrefillKey) : Keyed

    data class Ready(override val key: PrefillKey, val prefill: Prefill) : Keyed

    data class Missing(override val key: PrefillKey, val currency: CurrencyCode, val date: LocalDate) : Keyed

    data class Failed(override val key: PrefillKey) : Keyed
}
