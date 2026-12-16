package app.moneta.sync.client

import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.SignInResult
import app.moneta.core.model.common.WebSignInCheck
import app.moneta.core.model.money.CurrencyCode
import app.moneta.sync.protocol.api.PullResponse
import app.moneta.sync.protocol.api.SyncJson
import app.moneta.sync.protocol.api.SyncPaths
import app.moneta.sync.protocol.api.WebLoginStartRequest
import app.moneta.sync.protocol.api.WebLoginStartResponse
import app.moneta.sync.protocol.api.WebLoginStatusResponse
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** «Войти в веб-версию» on the phone against a real server; the browser side is plain HTTP. */
class SyncWebSignInTest {
    private val server = TestServer()
    private val phone = TestClient("phone", System.currentTimeMillis())
    private val browser = HttpClient(OkHttp)
    private val webSignIn = SyncWebSignIn(phone.engine)

    @AfterTest
    fun tearDown() {
        browser.close()
        phone.close()
        server.close()
    }

    private suspend fun startInBrowser(): WebLoginStartResponse = SyncJson.decodeFromString(
        WebLoginStartResponse.serializer(),
        browser.post(server.url + SyncPaths.WEB_LOGIN) {
            contentType(ContentType.Application.Json)
            setBody(SyncJson.encodeToString(WebLoginStartRequest.serializer(), WebLoginStartRequest("Firefox · Windows")))
        }.bodyAsText(),
    )

    @Test
    fun `WHEN the phone inspects the browser code EXPECT the browser name`() = runBlocking {
        // Prepare
        phone.engine.createFamily(server.url, server.secret, "Family", "Мама", "Pixel")
        val start = startInBrowser()

        // Do
        val actual = webSignIn.inspect(start.code)

        // Check
        val expected = WebSignInCheck.Found("Firefox · Windows")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the phone approves EXPECT the browser pulls the family data with its own token`() = runBlocking {
        // Prepare
        val account = phone.accounts.create(AccountInput("Card", AccountType.CARD, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 12, 1), null))
        phone.engine.createFamily(server.url, server.secret, "Family", "Мама", "Pixel")
        val start = startInBrowser()
        webSignIn.approve(start.code)
        val status = browser.get(server.url + SyncPaths.webLoginStatus(start.id)).bodyAsText()
        val token = SyncJson.decodeFromString(WebLoginStatusResponse.serializer(), status).session!!.token

        // Do
        val pull = browser.get(server.url + SyncPaths.PULL + "?after=0&limit=500") { bearerAuth(token) }.bodyAsText()
        val actual = SyncJson.decodeFromString(PullResponse.serializer(), pull).records.any { it.id == account.value.toString() }

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN the code is unknown EXPECT not found`() = runBlocking {
        // Prepare
        phone.engine.createFamily(server.url, server.secret, "Family", "Мама", "Pixel")

        // Do
        val actual = webSignIn.approve("ABCDEF")

        // Check
        assertEquals(SignInResult.NotFound, actual)
    }

    @Test
    fun `WHEN the phone is not in a family EXPECT not in family without asking the server`() = runBlocking {
        // Prepare
        server.close()

        // Do
        val actual = webSignIn.inspect("ABCDEF")

        // Check
        val expected = WebSignInCheck.Failed(SignInResult.NotInFamily)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the phone is in a family EXPECT its member name`() = runBlocking {
        // Prepare
        phone.engine.createFamily(server.url, server.secret, "Family", "Мама", "Pixel")

        // Do
        val actual = webSignIn.memberName()

        // Check
        assertEquals("Мама", actual)
    }
}
