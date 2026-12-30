package app.moneta.feature.backup.ui

import app.moneta.core.designsystem.mapping.connectorCheck
import app.moneta.core.designsystem.mapping.connectorSignInTexts
import androidx.compose.runtime.Composable
import app.moneta.core.model.common.ConnectorSignInCheck
import app.moneta.core.model.common.SignInResult

/** «Подключить Claude или Gemini»: код со страницы коннектора → кто и что получит от имени [member] → доступ разрешён. */
@Composable
internal fun ConnectorSignInDialog(
    member: String,
    inspect: suspend (code: String) -> ConnectorSignInCheck,
    approve: suspend (code: String) -> SignInResult,
    onDismiss: () -> Unit,
) {
    SignInDialog(
        texts = connectorSignInTexts,
        inspect = { code -> connectorCheck(inspect(code), member) },
        approve = approve,
        onDismiss = onDismiss,
    )
}
