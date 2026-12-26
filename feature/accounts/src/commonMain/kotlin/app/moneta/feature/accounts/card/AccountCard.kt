package app.moneta.feature.accounts.card

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.navigation.Navigator
import app.moneta.feature.accounts.list.AccountsDetail
import app.moneta.feature.accounts.navigation.AccountsSlots

@Composable
internal fun AccountCard(
    accountId: String,
    slots: AccountsSlots,
    navigator: Navigator,
    onShow: (AccountsDetail) -> Unit,
    onClose: () -> Unit,
) {
    Column {
        MtCardHeader("Счёт", onClose)
        Text("…")
    }
}
