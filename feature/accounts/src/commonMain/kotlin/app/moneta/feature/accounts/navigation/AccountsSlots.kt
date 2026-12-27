package app.moneta.feature.accounts.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import app.moneta.core.model.account.AccountId

/** What «Счета» shows but other modules draw. Filled by the app; the defaults are for previews and tests. */
@Immutable
class AccountsSlots(
    val person: @Composable (payeeId: String, onClose: () -> Unit, onGone: () -> Unit, onDebt: (kind: String) -> Unit) -> Unit = { _, _, _, _ -> },
    /** [onSaved] gets the person of the saved debt, `null` if unknown. */
    val debt: @Composable (payeeId: String?, kind: String?, onClose: () -> Unit, onSaved: (payeeId: String?) -> Unit) -> Unit = { _, _, _, _ -> },
    /** The operations of the account in the section «Операции». */
    val openOperations: (AccountId) -> Unit = {},
)
