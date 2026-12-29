package app.moneta.server

import app.moneta.server.auth.DeviceAuth
import app.moneta.server.web.WEB_CODE_TTL_MILLIS
import app.moneta.sync.protocol.api.ApiError
import app.moneta.sync.protocol.api.ApiErrors
import app.moneta.sync.protocol.api.FamilyResponse
import app.moneta.sync.protocol.api.SessionResponse
import app.moneta.sync.protocol.api.SyncHeaders
import app.moneta.sync.protocol.api.SyncPaths
import app.moneta.sync.protocol.api.WebCookieToken
import app.moneta.sync.protocol.api.WebLoginCodeRequest
import app.moneta.sync.protocol.api.WebLoginInspectResponse
import app.moneta.sync.protocol.api.WebLoginStartRequest
import app.moneta.sync.protocol.api.WebLoginStartResponse
import app.moneta.sync.protocol.api.WebLoginStatusResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.setCookie
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

/** Вход, который браузер хранит в cookie: кому он отдаётся, когда кончается и чего не видно странице. */
class WebCookieTest {
    private val fixture = ServerFixture()

    private class Browser(val http: HttpClient, val cookie: String, val session: SessionResponse, val answer: HttpResponse)

    private fun HttpRequestBuilder.page(cookie: String? = null) {
        header(SyncHeaders.PROTOCOL_VERSION, "1")
        if (cookie != null) header(HttpHeaders.Cookie, "moneta_web=$cookie")
    }

    private suspend fun HttpClient.start(): WebLoginStartResponse = post(SyncPaths.WEB_LOGIN) {
        contentType(ContentType.Application.Json)
        setBody(WebLoginStartRequest("Chrome · macOS", remember = true))
    }.body()

    private suspend fun HttpClient.approve(phone: SessionResponse, code: String): HttpResponse = post(SyncPaths.WEB_LOGIN_APPROVE) {
        bearer(phone.token)
        contentType(ContentType.Application.Json)
        setBody(WebLoginCodeRequest(code))
    }

    private suspend fun HttpClient.signIn(phone: SessionResponse, oldCookie: String? = null): Browser {
        val start = start()
        approve(phone, start.code)
        val answer = get(SyncPaths.webLoginStatus(start.id)) { page(oldCookie) }
        return Browser(this, answer.setCookie().single().value, answer.body<WebLoginStatusResponse>().session!!, answer)
    }

    private suspend fun Browser.family(cookie: String? = this.cookie, token: String = session.token): HttpResponse =
        http.get(SyncPaths.FAMILY) {
            page(cookie)
            bearer(token)
        }

    private fun ApplicationTestBuilder.client(): HttpClient {
        application { module(fixture.deps) }
        return jsonClient()
    }

    @Test
    fun `WHEN the browser signs in EXPECT the token only in a cookie closed to scripts and other sites`() = testApplication {
        // Prepare
        val client = client()
        val phone = client.createFamily(fixture.bootstrapSecret)

        // Do
        val browser = client.signIn(phone)

        // Check
        val cookie = browser.answer.setCookie().single()
        val body = browser.answer.bodyAsText()
        val expected = listOf<Any?>(true, "Strict", "/v1", 400 * 24 * 3_600, false, WebCookieToken.of(browser.session.deviceId))
        assertEquals(expected, listOf(cookie.httpOnly, cookie.extensions["SameSite"], cookie.path, cookie.maxAge, "mt_" in body, browser.session.token))
    }

    @Test
    fun `WHEN the site is behind TLS EXPECT a secure cookie`() = testApplication {
        // Prepare
        val client = client()
        val phone = client.createFamily(fixture.bootstrapSecret)
        val browser = client.signIn(phone)

        // Do
        val answer = client.get(SyncPaths.WEB_SESSION) {
            page(browser.cookie)
            header("X-Forwarded-Proto", "https")
        }

        // Check
        assertEquals(true, answer.setCookie().single().secure)
    }

    @Test
    fun `WHEN the page opens again EXPECT its session and the cookie prolonged`() = testApplication {
        // Prepare
        val client = client()
        val browser = client.signIn(client.createFamily(fixture.bootstrapSecret))

        // Do
        val answer = client.get(SyncPaths.WEB_SESSION) { page(browser.cookie) }

        // Check
        val cookie = answer.setCookie().single()
        val expected = listOf<Any?>(browser.session, browser.cookie, 400 * 24 * 3_600)
        assertEquals(expected, listOf(answer.body<SessionResponse>(), cookie.value, cookie.maxAge))
    }

    @Test
    fun `WHEN the browser was away for years EXPECT it still signed in and listed`() = testApplication {
        // Prepare
        val client = client()
        val phone = client.createFamily(fixture.bootstrapSecret)
        val browser = client.signIn(phone)
        fixture.clock.millis += DeviceAuth.WEB_IDLE_MILLIS * 40
        val listed = client.get(SyncPaths.FAMILY) { bearer(phone.token) }.body<FamilyResponse>().devices.single { it.id == browser.session.deviceId }

        // Do
        val actual = browser.family().status

        // Check
        assertEquals(HttpStatusCode.OK to null, actual to listed.revokedAt)
    }

    @Test
    fun `WHEN the request names another device EXPECT 401`() = testApplication {
        // Prepare
        val client = client()
        val phone = client.createFamily(fixture.bootstrapSecret)
        val browser = client.signIn(phone)

        // Do
        val actual = browser.family(token = WebCookieToken.of(phone.deviceId)).status

        // Check
        assertEquals(HttpStatusCode.Unauthorized, actual)
    }

    @Test
    fun `WHEN there is no cookie EXPECT the name of the device opens nothing`() = testApplication {
        // Prepare
        val client = client()
        val browser = client.signIn(client.createFamily(fixture.bootstrapSecret))

        // Do
        val actual = browser.family(cookie = null).status

        // Check
        assertEquals(HttpStatusCode.Unauthorized, actual)
    }

    @Test
    fun `WHEN only the cookie comes EXPECT 401 as from another site`() = testApplication {
        // Prepare
        val client = client()
        val browser = client.signIn(client.createFamily(fixture.bootstrapSecret))

        // Do
        val actual = client.get(SyncPaths.FAMILY) { page(browser.cookie) }.status

        // Check
        assertEquals(HttpStatusCode.Unauthorized, actual)
    }

    @Test
    fun `WHEN another site leads the browser to an approved login EXPECT 400 and the login intact`() = testApplication {
        // Prepare
        val client = client()
        val phone = client.createFamily(fixture.bootstrapSecret)
        val start = client.start()
        client.approve(phone, start.code)

        // Do
        val foreign = client.get(SyncPaths.webLoginStatus(start.id))

        // Check
        val own = client.get(SyncPaths.webLoginStatus(start.id)) { page() }.body<WebLoginStatusResponse>().status
        val expected = listOf<Any?>(HttpStatusCode.BadRequest, 0, WebLoginStatusResponse.APPROVED)
        assertEquals(expected, listOf(foreign.status, foreign.setCookie().size, own))
    }

    @Test
    fun `WHEN the browser signs out EXPECT the cookie removed and the sign-in dead`() = testApplication {
        // Prepare
        val client = client()
        val browser = client.signIn(client.createFamily(fixture.bootstrapSecret))

        // Do
        val answer = client.delete(SyncPaths.device(browser.session.deviceId)) {
            page(browser.cookie)
            bearer(browser.session.token)
        }

        // Check
        val cookie = answer.setCookie().single()
        val after = client.get(SyncPaths.WEB_SESSION) { page(browser.cookie) }.status
        assertEquals(listOf<Any?>("", 0, HttpStatusCode.Unauthorized), listOf(cookie.value, cookie.maxAge, after))
    }

    @Test
    fun `WHEN the phone revokes the browser EXPECT device_revoked`() = testApplication {
        // Prepare
        val client = client()
        val phone = client.createFamily(fixture.bootstrapSecret)
        val browser = client.signIn(phone)
        client.delete(SyncPaths.device(browser.session.deviceId)) { bearer(phone.token) }

        // Do
        val actual = client.get(SyncPaths.WEB_SESSION) { page(browser.cookie) }.body<ApiError>()

        // Check
        assertEquals(ApiError(ApiErrors.DEVICE_REVOKED), actual)
    }

    @Test
    fun `WHEN the browser signs in over an old sign-in EXPECT one live device of it`() = testApplication {
        // Prepare
        val client = client()
        val phone = client.createFamily(fixture.bootstrapSecret)
        val first = client.signIn(phone)

        // Do
        val second = client.signIn(phone, oldCookie = first.cookie)

        // Check
        val live = second.family().body<FamilyResponse>().devices.filter { it.kind == "web" && it.revokedAt == null }.map { it.id }
        assertEquals(listOf(second.session.deviceId), live)
    }

    @Test
    fun `WHEN an old tab leaves beside a remembered sign-in EXPECT the cookie kept`() = testApplication {
        // Prepare
        val client = client()
        val phone = client.createFamily(fixture.bootstrapSecret)
        val browser = client.signIn(phone)
        val start = client.post(SyncPaths.WEB_LOGIN) {
            contentType(ContentType.Application.Json)
            setBody("""{"deviceName":"Old tab"}""")
        }.body<WebLoginStartResponse>()
        client.approve(phone, start.code)
        val old = client.get(SyncPaths.webLoginStatus(start.id)).body<WebLoginStatusResponse>().session!!

        // Do
        val answer = client.delete(SyncPaths.device(old.deviceId)) {
            page(browser.cookie)
            bearer(old.token)
        }

        // Check
        assertEquals(listOf<Any?>(HttpStatusCode.NoContent, 0, true), listOf(answer.status, answer.setCookie().size, old.token.startsWith("mt_")))
    }

    @Test
    fun `WHEN the code is almost an hour old EXPECT it works, and not after the hour`() = testApplication {
        // Prepare
        val client = client()
        val phone = client.createFamily(fixture.bootstrapSecret)
        val code = client.start().code
        suspend fun inspect() = client.post(SyncPaths.WEB_LOGIN_INSPECT) {
            bearer(phone.token)
            contentType(ContentType.Application.Json)
            setBody(WebLoginCodeRequest(code))
        }

        // Do
        fixture.clock.millis += WEB_CODE_TTL_MILLIS - 1
        val before = inspect().body<WebLoginInspectResponse>().deviceName
        fixture.clock.millis += 1
        val after = inspect().status

        // Check
        assertEquals(listOf<Any?>("Chrome · macOS", HttpStatusCode.NotFound, 3_600_000L), listOf(before, after, WEB_CODE_TTL_MILLIS))
    }

    @Test
    fun `WHEN one network asks for many codes EXPECT it pushes out only its own`() = testApplication {
        // Prepare
        val client = client()
        val first = client.start()

        // Do
        repeat(app.moneta.server.auth.CodeLogins.MAX_PENDING_PER_OWNER) { client.start() }

        // Check
        val actual = client.get(SyncPaths.webLoginStatus(first.id)) { page() }.status
        assertEquals(HttpStatusCode.NotFound, actual)
    }
}
