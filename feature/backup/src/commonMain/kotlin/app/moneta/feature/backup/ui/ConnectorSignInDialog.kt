package app.moneta.feature.backup.ui

import androidx.compose.runtime.Composable
import app.moneta.core.model.common.ConnectorSignInCheck
import app.moneta.core.model.common.SignInResult

/** «Подключить Claude»: код со страницы коннектора → что получит Claude от имени [member] → доступ разрешён. */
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

internal val connectorSignInTexts = SignInDialogTexts(
    codeIcon = "smart_toy",
    codeTitle = "Подключить Claude",
    codeText = "В Claude нажмите «Подключить» у коннектора moneta и введите код, который покажет страница.",
    codePlaceholder = "Код со страницы",
    confirmTitle = "Разрешить доступ?",
    confirmButton = "Разрешить доступ",
    doneTitle = "Доступ разрешён",
    doneText = "Вернитесь на страницу подключения — она сама откроет Claude. Отключить можно в «Ещё» → «Синхронизация».",
    error = ::connectorSignInError,
)

/** The client named itself: what stands first says who really gets access, whatever that name is. */
internal fun connectorCheck(check: ConnectorSignInCheck, member: String): SignInCheck = when (check) {
    is ConnectorSignInCheck.Found -> SignInCheck.Found(
        confirmText = connectorConfirmText(check.client, member),
        warning = "Доступ получит тот, у кого открыта страница с этим кодом. Убедитесь, что она открыта у вас.",
    )
    is ConnectorSignInCheck.Failed -> SignInCheck.Failed(check.reason)
}

private fun connectorConfirmText(client: String, member: String): String = listOf(
    "Подключение назвалось $client, проверить это moneta не может.",
    "Claude сможет читать и менять данные семьи — операции, счета, бюджет — от имени $member. " +
        "Всё, что он прочитает, уходит на серверы Anthropic.",
    "Разрешайте, только если сами начали подключение. Если код вам прислали или продиктовали — нажмите «Отмена».",
).joinToString("\n\n")

private fun connectorSignInError(result: SignInResult): String? = when (result) {
    SignInResult.Approved -> null
    SignInResult.NotFound ->
        "Код не подошёл или устарел. Проверьте, что он со страницы подключения Claude, или получите там новый."
    SignInResult.NotInFamily -> "Подключить Claude можно только с устройства, которое в семье."
    SignInResult.RateLimited -> "Слишком много попыток. Подождите минуту и попробуйте снова."
    SignInResult.ServerError -> "Сервер не смог подтвердить доступ. Попробуйте позже."
    SignInResult.Offline -> "Нет связи с сервером. Проверьте интернет и попробуйте ещё раз."
}
