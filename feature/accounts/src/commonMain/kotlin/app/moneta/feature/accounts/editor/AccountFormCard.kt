package app.moneta.feature.accounts.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.model.account.AccountType

@Composable
internal fun NewAccountCard(type: AccountType?, onClose: () -> Unit, onCreated: (accountId: String) -> Unit) {
    Column {
        MtCardHeader("Новый счёт", onClose)
        Text("…")
    }
}

@Composable
internal fun EditAccountCard(accountId: String, onClose: () -> Unit, onSaved: () -> Unit, onGone: () -> Unit) {
    Column {
        MtCardHeader("Изменить счёт", onClose)
        Text("…")
    }
}
