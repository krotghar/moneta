package app.moneta.feature.backup.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import app.moneta.core.designsystem.mapping.SignInCheck
import app.moneta.core.designsystem.mapping.webCheck
import app.moneta.core.designsystem.mapping.webConfirmText
import app.moneta.core.designsystem.mapping.webSignInTexts
import app.moneta.core.model.common.SignInResult
import app.moneta.core.model.common.WebLoginLinkInbox
import app.moneta.core.model.common.WebSignIn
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

/** The sign-in whose QR the camera read: the code is filled in, letting the browser in is still up to the user. */
@Composable
fun WebSignInLinkDialog(links: WebLoginLinkInbox, webSignIn: WebSignIn) {
    val pending by links.pending.collectAsState()
    val code = pending ?: return
    key(code) {
        SignInDialog(
            texts = webSignInTexts,
            inspect = { typed -> webSignIn.checkForDialog(typed) },
            approve = webSignIn::approve,
            onDismiss = links::consume,
            initialCode = code,
        )
    }
}

internal suspend fun WebSignIn.checkForDialog(code: String): SignInCheck {
    val member = memberName() ?: return SignInCheck.Failed(SignInResult.NotInFamily)
    return when (val check = inspect(code)) {
        is WebSignInCheck.Found -> SignInCheck.Found(webConfirmText(check.browser, member), warning = linkCodeText(code))
        is WebSignInCheck.Failed -> SignInCheck.Failed(check.reason)
    }
}

/** A link may come from a stranger, whose code is on no screen in front of the user. */
internal fun linkCodeText(code: String): String = "Сверьте код с экраном компьютера: ${code.take(3)} ${code.drop(3)}"
