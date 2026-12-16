package app.moneta.feature.accounts.list

import androidx.compose.runtime.Composable
import app.moneta.core.navigation.Navigator
import app.moneta.feature.accounts.card.AccountCardScreen
import app.moneta.feature.accounts.editor.AccountFormScreen

/** The right column of «Счета» on a wide window: the card of the selected account, or the form of a new one. */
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
