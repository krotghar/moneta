package app.moneta.core.designsystem.mapping

import app.moneta.core.model.common.ConnectorSignInCheck
import app.moneta.core.model.common.SignInResult
import app.moneta.core.model.common.WebSignInCheck

const val SIGN_IN_CODE_LENGTH = 6

/** What was typed, as the server keeps the code. */
fun signInCode(input: String): String = input.uppercase().filter { it.isLetterOrDigit() }.take(SIGN_IN_CODE_LENGTH)

/** What one sign-in by code says and shows; the steps and their behaviour are the same for all of them. */
class SignInDialogTexts(
    val codeIcon: String,
    val codeTitle: String,
    val codeText: String,
    val codePlaceholder: String,
    val confirmTitle: String,
    val confirmButton: String,
    val doneTitle: String,
    val doneText: String,
    val error: (SignInResult) -> String?,
)

sealed interface SignInCheck {
    data class Found(val confirmText: String, val warning: String? = null) : SignInCheck

    data class Failed(val reason: SignInResult) : SignInCheck
}

val webSignInTexts = SignInDialogTexts(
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

fun webConfirmText(browser: String, member: String): String =
    "Браузер «$browser» получит доступ ко всем данным семьи — операциям, счетам, бюджету — и " +
        "сможет их менять от имени $member. Подтверждайте, только если сами открыли moneta на своём " +
        "компьютере. Если код или ссылку вам прислали или продиктовали — нажмите «Отмена»."

private fun webSignInError(result: SignInResult): String? = when (result) {
    SignInResult.Approved -> null
    SignInResult.NotFound -> "Код не подошёл или устарел — введите тот, что браузер показывает сейчас."
    SignInResult.NotInFamily -> "Войти можно только с устройства, которое в семье."
    SignInResult.RateLimited -> "Слишком много попыток. Подождите минуту и попробуйте снова."
    SignInResult.ServerError -> "Сервер не смог подтвердить вход. Попробуйте позже."
    SignInResult.Offline -> "Нет связи с сервером. Проверьте интернет и попробуйте ещё раз."
}

fun webCheck(check: WebSignInCheck, member: String): SignInCheck = when (check) {
    is WebSignInCheck.Found -> SignInCheck.Found(webConfirmText(check.browser, member))
    is WebSignInCheck.Failed -> SignInCheck.Failed(check.reason)
}

/** A link may come from a stranger, whose code is on no screen in front of the user. */
fun linkCodeText(code: String): String = "Сверьте код с экраном компьютера: ${code.take(3)}\u00A0${code.drop(3)}"

val connectorSignInTexts = SignInDialogTexts(
    codeIcon = "smart_toy",
    codeTitle = "Подключить Claude или Gemini",
    codeText = "Начните подключение moneta в Claude или Gemini и введите код, который покажет страница.",
    codePlaceholder = "Код со страницы",
    confirmTitle = "Разрешить доступ?",
    confirmButton = "Разрешить доступ",
    doneTitle = "Доступ разрешён",
    doneText = "Вернитесь на страницу подключения — она сама вернёт вас в чат. Отключить можно в «Ещё» → «Синхронизация».",
    error = ::connectorSignInError,
)

/** The client named itself: what stands first says who really gets access, whatever that name is. */
fun connectorCheck(check: ConnectorSignInCheck, member: String): SignInCheck = when (check) {
    is ConnectorSignInCheck.Found -> SignInCheck.Found(
        confirmText = connectorConfirmText(check, member),
        warning = "Доступ получит тот, у кого открыта страница с этим кодом. Убедитесь, что она открыта у вас.",
    )
    is ConnectorSignInCheck.Failed -> SignInCheck.Failed(check.reason)
}

private fun connectorConfirmText(found: ConnectorSignInCheck.Found, member: String): String = listOf(
    "Подключение назвалось ${found.client}, проверить это moneta не может.",
    "${found.assistant} сможет читать и менять данные семьи — операции, счета, бюджет — от имени $member. " +
        "Всё, что он прочитает, уходит на серверы ${found.recipient}.",
    "Разрешайте, только если сами начали подключение. Если код вам прислали или продиктовали — нажмите «Отмена».",
).joinToString("\n\n")

private fun connectorSignInError(result: SignInResult): String? = when (result) {
    SignInResult.Approved -> null
    SignInResult.NotFound ->
        "Код не подошёл или устарел. Проверьте, что он со страницы подключения Claude или Gemini, или получите там новый."
    SignInResult.NotInFamily -> "Подключить помощника можно только с устройства, которое в семье."
    SignInResult.RateLimited -> "Слишком много попыток. Подождите минуту и попробуйте снова."
    SignInResult.ServerError -> "Сервер не смог подтвердить доступ. Попробуйте позже."
    SignInResult.Offline -> "Нет связи с сервером. Проверьте интернет и попробуйте ещё раз."
}
