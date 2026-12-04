package app.moneta.feature.operations.entry.logic

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import kotlinx.datetime.LocalDate

/** Balances of the entry screen as they will be once the draft is saved. */
internal object LiveBalance {

    /**
     * The balance of [accountId] after [draft] is saved. [balances] count the operations dated on or before [today], so
     * [stored] (the operation being edited) is taken back only when it is among them. An account the draft gives no
     * amount for (empty amount, no amount in the account currency yet) keeps its balance as it is.
     */
    fun of(
        accountId: AccountId,
        draft: EntryDraft,
        accounts: List<Account>,
        balances: Map<AccountId, Money>,
        stored: Operation?,
        today: LocalDate,
    ): Money? {
        val balance = balances[accountId] ?: return null
        val typed = draftEffect(draft, accounts)[accountId] ?: return balance
        val counted = stored?.takeIf { it.date <= today }?.let { storedEffect(it.details)[accountId] } ?: 0L
        return Money(balance.amountMinor - counted + typed, balance.currency)
    }

    /** Signed change of each account by [draft], in the account currency; an account without a typed amount is absent. */
    private fun draftEffect(draft: EntryDraft, accounts: List<Account>): Map<AccountId, Long> {
        val from = accounts.firstOrNull { it.id == draft.accountId } ?: return emptyMap()
        return when (draft.kind) {
            EntryKind.Expense, EntryKind.Income -> {
                val foreign = PrefillKey.foreignCurrency(draft, from) != null
                val amount = (if (foreign) draft.toAmount else draft.amount).minor(from) ?: return emptyMap()
                mapOf(from.id to if (draft.kind == EntryKind.Expense) -amount else amount)
            }
            EntryKind.Transfer -> {
                val effect = mutableMapOf<AccountId, Long>()
                val fromAmount = draft.amount.minor(from)
                fromAmount?.let { effect[from.id] = -it }
                val to = accounts.firstOrNull { it.id == draft.toAccountId }
                val toAmount = when {
                    to == null -> null
                    to.currency == from.currency -> fromAmount
                    else -> draft.toAmount.minor(to)
                }
                if (to != null && toAmount != null) effect[to.id] = (effect[to.id] ?: 0L) + toAmount
                effect
            }
        }
    }

    private fun storedEffect(details: OperationDetails): Map<AccountId, Long> = when (details) {
        is OperationDetails.Expense -> mapOf(details.accountId to -details.amountMinor)
        is OperationDetails.Income -> mapOf(details.accountId to details.amountMinor)
        is OperationDetails.Transfer -> buildMap {
            put(details.fromAccountId, -details.fromAmountMinor)
            put(details.toAccountId, (get(details.toAccountId) ?: 0L) + details.toAmountMinor)
        }
        is OperationDetails.Debt -> emptyMap()
    }

    private fun AmountExpression.minor(account: Account): Long? =
        (evaluate(CurrencyMinorUnits.of(account.currency)) as? AmountResult.Value)?.minor
}
