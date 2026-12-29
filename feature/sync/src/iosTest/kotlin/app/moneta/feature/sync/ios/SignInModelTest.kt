package app.moneta.feature.sync.ios

import app.moneta.core.designsystem.mapping.SignInCheck
import app.moneta.core.designsystem.mapping.webSignInTexts
import app.moneta.core.model.common.SignInResult
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

private val found = SignInCheck.Found("Браузер получит доступ")

class SignInModelTest {
    private val approved = mutableListOf<String>()

    private fun TestScope.model(check: suspend (String) -> SignInCheck, result: SignInResult = SignInResult.Approved) =
        SignInModel(TestScope(UnconfinedTestDispatcher(testScheduler)), webSignInTexts, check) { code -> result.also { approved += code } }

    @Test
    fun `WHEN the whole code is typed EXPECT the question first and nothing approved`() = runTest {
        // Prepare
        val model = model({ found })
        val expected = SignInStage.Confirm(found) to emptyList<String>()

        // Do
        model.type("ab-12cd")
        val actual = model.stage to approved.toList()

        // Check
        assertEquals<Any?>(expected, actual)
    }

    @Test
    fun `WHEN allowed after the question EXPECT the same code approved and done`() = runTest {
        // Prepare
        val model = model({ found })
        val expected = SignInStage.Done to listOf("AB12CD")

        // Do
        model.type("ab12cd")
        model.allow()
        val actual = model.stage to approved.toList()

        // Check
        assertEquals<Any?>(expected, actual)
    }

    @Test
    fun `WHEN the check throws EXPECT the reason said and the code asked again`() = runTest {
        // Prepare
        val model = model({ error("broken") })
        val expected = SignInStage.Code to webSignInTexts.error(SignInResult.ServerError)

        // Do
        model.type("AB12CD")
        val actual = model.stage to model.error

        // Check
        assertEquals<Any?>(expected, actual)
    }

    @Test
    fun `WHEN the approval is refused EXPECT back to the code with the reason`() = runTest {
        // Prepare
        val model = model({ found }, SignInResult.NotFound)
        val expected = SignInStage.Code to webSignInTexts.error(SignInResult.NotFound)

        // Do
        model.type("AB12CD")
        assertIs<SignInStage.Confirm>(model.stage)
        model.allow()
        val actual = model.stage to model.error

        // Check
        assertEquals<Any?>(expected, actual)
    }
}
