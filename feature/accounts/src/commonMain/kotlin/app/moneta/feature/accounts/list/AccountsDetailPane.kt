package app.moneta.feature.accounts.list

import androidx.compose.runtime.Composable
import app.moneta.core.navigation.Navigator
import app.moneta.feature.accounts.card.AccountCardScreen
import app.moneta.feature.accounts.editor.AccountFormScreen

/**
 * The card of «Счета» on a wide window: the selected account, or the form of a new one. [onClose] is for a form that was
 * left and an account that was deleted: the card goes without asking.
 */
@Composable
internal fun AccountsDetailPane(
    navigator: Navigator,
    detail: AccountsDetail,
    onClose: () -> Unit,
    onCreated: (accountId: String) -> Unit,
) {
    when (detail) {
        is AccountsDetail.Card -> AccountCardScreen(navigator, detail.accountId, onClose = onClose)
        AccountsDetail.New -> AccountFormScreen(
            navigator,
            onClose = onClose,
            onCreated = { onCreated(it.value.toString()) },
        )
    }
}
