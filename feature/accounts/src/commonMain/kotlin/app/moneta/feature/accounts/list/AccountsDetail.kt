package app.moneta.feature.accounts.list

import androidx.compose.runtime.saveable.Saver

/** What the right column of «Счета» shows on a wide window; nothing selected is `null`. */
internal sealed interface AccountsDetail {
    data class Card(val accountId: String) : AccountsDetail

    data object New : AccountsDetail
}

private const val NEW_KEY = "new"
private const val CARD_PREFIX = "card:"

internal val AccountsDetailSaver: Saver<AccountsDetail?, String> = Saver(
    save = { detail ->
        when (detail) {
            null -> ""
            AccountsDetail.New -> NEW_KEY
            is AccountsDetail.Card -> CARD_PREFIX + detail.accountId
        }
    },
    restore = { saved ->
        when {
            saved == NEW_KEY -> AccountsDetail.New
            saved.startsWith(CARD_PREFIX) -> AccountsDetail.Card(saved.removePrefix(CARD_PREFIX))
            else -> null
        }
    },
)

/** The account in the card is gone from the list (deleted elsewhere): close the column. The new-account form stays. */
internal fun onAccountsChanged(detail: AccountsDetail?, ids: Set<String>): AccountsDetail? =
    if (detail is AccountsDetail.Card && detail.accountId !in ids) null else detail
