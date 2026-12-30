package app.moneta.feature.sync.ios

import app.moneta.core.designsystem.mapping.SignInCheck
import app.moneta.core.designsystem.mapping.webSignInTexts
import app.moneta.core.model.common.SignInResult
import kotlinx.coroutines.CompletableDeferred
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

    @Test
    fun `WHEN a code is read from a link EXPECT it to be compared with the screen and nothing approved`() = runTest {
        // Prepare
        val model = model({ found })
        val expected = SignInStage.Confirm(found.copy(warning = "Сверьте код с экраном компьютера: AB1\u00A02CD")) to emptyList<String>()

        // Do
        model.offer("AB12CD")
        val actual = model.stage to approved.toList()

        // Check
        assertEquals<Any?>(expected, actual)
    }

    @Test
    fun `WHEN the same QR is read again EXPECT one request until another code comes`() = runTest {
        // Prepare
        val asked = mutableListOf<String>()
        val model = model({ code -> found.also { asked += code } })
        val expected = listOf("AB12CD", "XY34ZW")

        // Do
        listOf("AB12CD", "AB12CD", "XY34ZW", "XY34ZW").forEach(model::offer)
        val actual = asked.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the read code has expired EXPECT the reason said and another one typed without the comparison`() = runTest {
        // Prepare
        val model = model({ code -> if (code == "AB12CD") SignInCheck.Failed(SignInResult.NotFound) else found })
        val expected = listOf(webSignInTexts.error(SignInResult.NotFound), SignInStage.Confirm(found))

        // Do
        model.offer("AB12CD")
        val refusal = model.error
        model.type("XY34ZW")
        val actual = listOf(refusal, model.stage)

        // Check
        assertEquals<Any?>(expected, actual)
    }

    @Test
    fun `WHEN another code is read while one is checked EXPECT the question about the last one`() = runTest {
        // Prepare
        val answer = CompletableDeferred<SignInCheck>()
        val model = model({ code -> if (code == "AB12CD") answer.await() else found })
        val expected = "XY34ZW" to SignInStage.Confirm(found.copy(warning = "Сверьте код с экраном компьютера: XY3\u00A04ZW"))

        // Do
        model.offer("AB12CD")
        model.offer("XY34ZW")
        answer.complete(found)
        val actual = model.code to model.stage

        // Check
        assertEquals<Any?>(expected, actual)
    }
}
