package app.moneta.feature.backup.ui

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
        inspect = { code ->
            when (val check = inspect(code)) {
                is WebSignInCheck.Found -> SignInCheck.Found(webConfirmText(check.browser, member))
                is WebSignInCheck.Failed -> SignInCheck.Failed(check.reason)
            }
        },
        approve = approve,
        onDismiss = onDismiss,
    )
}

internal val webSignInTexts = SignInDialogTexts(
    codeIcon = "computer",
    codeTitle = "Вход в веб-версию",
    codeText = "Откройте moneta в браузере на компьютере и введите код, который он показывает.",
    codePlaceholder = "Код из браузера",
    confirmTitle = "Разрешить вход?",
    confirmButton = "Разрешить вход",
    doneTitle = "Вход подтверждён",
    doneText = "Вернитесь в браузер.",
    error = ::webSignInError,
)

internal fun webConfirmText(browser: String, member: String): String =
    "Браузер «$browser» получит доступ ко всем данным семьи — операциям, счетам, бюджету — и " +
        "сможет их менять от имени $member. Подтверждайте, только если сами открыли moneta на своём " +
        "компьютере. Если код вам прислали или продиктовали — нажмите «Отмена»."

private fun webSignInError(result: SignInResult): String? = when (result) {
    SignInResult.Approved -> null
    SignInResult.NotFound -> "Код не подошёл или устарел — обновите страницу в браузере и введите новый."
    SignInResult.NotInFamily -> "Войти можно только с устройства, которое в семье."
    SignInResult.RateLimited -> "Слишком много попыток. Подождите минуту и попробуйте снова."
    SignInResult.ServerError -> "Сервер не смог подтвердить вход. Попробуйте позже."
    SignInResult.Offline -> "Нет связи с сервером. Проверьте интернет и попробуйте ещё раз."
}
