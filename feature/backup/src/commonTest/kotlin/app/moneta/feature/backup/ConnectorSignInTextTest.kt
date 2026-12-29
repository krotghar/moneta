package app.moneta.feature.backup

import app.moneta.core.model.common.ConnectorSignInCheck
import app.moneta.core.designsystem.mapping.SignInCheck
import app.moneta.core.designsystem.mapping.connectorCheck
import kotlin.test.Test
import kotlin.test.assertEquals

class ConnectorSignInTextTest {

    @Test
    fun `WHEN Claude waits for the code EXPECT the warning about the page first`() {
        // Prepare
        val check = ConnectorSignInCheck.Found("Claude", "claude.ai", "Claude", "Anthropic")
        val expected: SignInCheck = SignInCheck.Found(
            confirmText = "Подключение назвалось Claude, проверить это moneta не может.\n\n" +
                "Claude сможет читать и менять данные семьи — операции, счета, бюджет — от имени Мама. " +
                "Всё, что он прочитает, уходит на серверы Anthropic.\n\n" +
                "Разрешайте, только если сами начали подключение. Если код вам прислали или продиктовали — нажмите «Отмена».",
            warning = "Доступ получит тот, у кого открыта страница с этим кодом. Убедитесь, что она открыта у вас.",
        )

        // Do
        val actual = connectorCheck(check, "Мама")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Claude Code waits for the code EXPECT the warning about the page first`() {
        // Prepare
        val check = ConnectorSignInCheck.Found("Claude Code", "localhost", "Claude", "Anthropic")
        val expected: SignInCheck = SignInCheck.Found(
            confirmText = "Подключение назвалось Claude Code, проверить это moneta не может.\n\n" +
                "Claude сможет читать и менять данные семьи — операции, счета, бюджет — от имени Мама. " +
                "Всё, что он прочитает, уходит на серверы Anthropic.\n\n" +
                "Разрешайте, только если сами начали подключение. Если код вам прислали или продиктовали — нажмите «Отмена».",
            warning = "Доступ получит тот, у кого открыта страница с этим кодом. Убедитесь, что она открыта у вас.",
        )

        // Do
        val actual = connectorCheck(check, "Мама")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Gemini CLI waits for the code EXPECT the warning about the page first`() {
        // Prepare
        val check = ConnectorSignInCheck.Found("Gemini CLI", "localhost", "Gemini", "Google")
        val expected: SignInCheck = SignInCheck.Found(
            confirmText = "Подключение назвалось Gemini CLI, проверить это moneta не может.\n\n" +
                "Gemini сможет читать и менять данные семьи — операции, счета, бюджет — от имени Мама. " +
                "Всё, что он прочитает, уходит на серверы Google.\n\n" +
                "Разрешайте, только если сами начали подключение. Если код вам прислали или продиктовали — нажмите «Отмена».",
            warning = "Доступ получит тот, у кого открыта страница с этим кодом. Убедитесь, что она открыта у вас.",
        )

        // Do
        val actual = connectorCheck(check, "Мама")

        // Check
        assertEquals(expected, actual)
    }
}
