package app.moneta.feature.backup.ui

import app.moneta.core.designsystem.mapping.webCheck
import app.moneta.core.designsystem.mapping.webSignInTexts
import androidx.compose.runtime.Composable
import app.moneta.core.model.common.SignInResult
import app.moneta.core.model.common.WebSignInCheck

/**
 * «Войти в веб-версию»: код из браузера → что подтверждаете (браузер получит все данные семьи от имени [member]) →
 * подтверждено.
 */
@Composable
internal fun WebSignInDialog(
    member: String,
    inspect: suspend (code: String) -> WebSignInCheck,
    approve: suspend (code: String) -> SignInResult,
    onDismiss: () -> Unit,
) {
    SignInDialog(
        texts = webSignInTexts,
        inspect = { code -> webCheck(inspect(code), member) },
        approve = approve,
        onDismiss = onDismiss,
    )
}
