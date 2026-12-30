package app.moneta.server

import app.moneta.server.auth.DeviceAuth
import app.moneta.server.report.LoginStartResponse
import app.moneta.server.web.WEB_CODE_TTL_MILLIS
import app.moneta.server.report.ReportPaths
import app.moneta.sync.protocol.api.ApiError
import app.moneta.sync.protocol.api.ApiErrors
import app.moneta.sync.protocol.api.DeviceKinds
import app.moneta.sync.protocol.api.FamilyResponse
import app.moneta.sync.protocol.api.ReportLoginApproveRequest
import app.moneta.sync.protocol.api.Role
import app.moneta.sync.protocol.api.SessionResponse
import app.moneta.sync.protocol.api.SyncPaths
import app.moneta.sync.protocol.api.WebLoginCodeRequest
import app.moneta.sync.protocol.api.WebLoginInspectResponse
import app.moneta.sync.protocol.api.WebLoginStartRequest
import app.moneta.sync.protocol.api.WebLoginStartResponse
import app.moneta.sync.protocol.api.WebLoginStatusResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

private const val DAY = 24L * 3_600_000

private suspend fun HttpClient.startWebLogin(deviceName: String = "Chrome · macOS"): WebLoginStartResponse =
    post(SyncPaths.WEB_LOGIN) {
        contentType(ContentType.Application.Json)
        setBody(WebLoginStartRequest(deviceName))
    }.body()

private suspend fun HttpClient.inspectWebLogin(deviceToken: String, code: String): HttpResponse =
    post(SyncPaths.WEB_LOGIN_INSPECT) {
        bearer(deviceToken)
        contentType(ContentType.Application.Json)
        setBody(WebLoginCodeRequest(code))
    }

private suspend fun HttpClient.approveWebLogin(deviceToken: String?, code: String): HttpResponse =
    post(SyncPaths.WEB_LOGIN_APPROVE) {
        if (deviceToken != null) bearer(deviceToken)
        contentType(ContentType.Application.Json)
        setBody(WebLoginCodeRequest(code))
    }

private suspend fun HttpClient.pollWebLogin(id: String): HttpResponse = get(SyncPaths.webLoginStatus(id))

/** Полный вход: браузер стартует, [approverToken] подтверждает, браузер забирает сессию. */
private suspend fun HttpClient.webSession(approverToken: String): SessionResponse {
    val start = startWebLogin()
    approveWebLogin(approverToken, start.code)
    return pollWebLogin(start.id).body<WebLoginStatusResponse>().session!!
}

private suspend fun HttpClient.family(token: String): HttpResponse = get(SyncPaths.FAMILY) { bearer(token) }

class WebLoginRoutesTest {

    @Test
    fun `WHEN a web login is not approved yet EXPECT pending`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val start = client.startWebLogin()

        // Do
        val actual = client.pollWebLogin(start.id).body<WebLoginStatusResponse>()

        // Check
        val expected = WebLoginStatusResponse(WebLoginStatusResponse.PENDING)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a member approves a web login EXPECT a session of the same member and family`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val member = client.joinFamily(client.createInvite(owner.token).code)
        val start = client.startWebLogin()
        client.approveWebLogin(member.token, start.code.lowercase())

        // Do
        val session = client.pollWebLogin(start.id).body<WebLoginStatusResponse>().session!!
        val actual = Triple(session.familyId, session.memberId, session.role)

        // Check
        val expected = Triple(member.familyId, member.memberId, Role.MEMBER)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the browser uses its session EXPECT it is a web device of the family with its name`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val web = client.webSession(owner.token)

        // Do
        val device = client.family(web.token).body<FamilyResponse>().devices.single { it.id == web.deviceId }
        val actual = device.name to device.kind

        // Check
        val expected = "Chrome · macOS" to DeviceKinds.WEB
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the approved web login was already taken EXPECT 404`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val start = client.startWebLogin()
        client.approveWebLogin(owner.token, start.code)
        client.pollWebLogin(start.id)

        // Do
        val actual = client.pollWebLogin(start.id).status

        // Check
        assertEquals(HttpStatusCode.NotFound, actual)
    }

    @Test
    fun `WHEN the phone inspects a web code EXPECT the cleaned browser name`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val start = client.startWebLogin("  Chrome‮  ·\nmacOS ")

        // Do
        val actual = client.inspectWebLogin(owner.token, start.code).body<WebLoginInspectResponse>()

        // Check
        val expected = WebLoginInspectResponse("Chrome · macOS", start.expiresAt)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the browser sends a blank name EXPECT the phone sees Браузер`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val start = client.startWebLogin(" ​ ")

        // Do
        val actual = client.inspectWebLogin(owner.token, start.code).body<WebLoginInspectResponse>().deviceName

        // Check
        val expected = "Браузер"
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the code of the report site is approved as a web login EXPECT 404`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val report = client.post(ReportPaths.LOGIN).body<LoginStartResponse>()

        // Do
        val actual = client.approveWebLogin(owner.token, report.code).status

        // Check
        assertEquals(HttpStatusCode.NotFound, actual)
    }

    @Test
    fun `WHEN a web code is approved on the report site EXPECT 404`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val start = client.startWebLogin()

        // Do
        val actual = client.post(SyncPaths.REPORT_LOGIN_APPROVE) {
            bearer(owner.token)
            contentType(ContentType.Application.Json)
            setBody(ReportLoginApproveRequest(start.code))
        }.status

        // Check
        assertEquals(HttpStatusCode.NotFound, actual)
    }

    @Test
    fun `WHEN the web code expired EXPECT approve gets 404`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val start = client.startWebLogin()
        fixture.clock.millis += WEB_CODE_TTL_MILLIS

        // Do
        val actual = client.approveWebLogin(owner.token, start.code).status

        // Check
        assertEquals(HttpStatusCode.NotFound, actual)
    }

    @Test
    fun `WHEN the approving device is revoked before the browser polls EXPECT 404`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val member = client.joinFamily(client.createInvite(owner.token).code)
        val start = client.startWebLogin()
        client.approveWebLogin(member.token, start.code)
        client.delete(SyncPaths.device(member.deviceId)) { bearer(owner.token) }

        // Do
        val actual = client.pollWebLogin(start.id).status

        // Check
        assertEquals(HttpStatusCode.NotFound, actual)
    }

    @Test
    fun `WHEN a web device approves a web login EXPECT 403`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val web = client.webSession(owner.token)
        val start = client.startWebLogin()

        // Do
        val actual = client.approveWebLogin(web.token, start.code).status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN approving a web login without a token EXPECT 401`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val start = client.startWebLogin()

        // Do
        val actual = client.approveWebLogin(null, start.code).status

        // Check
        assertEquals(HttpStatusCode.Unauthorized, actual)
    }

    @Test
    fun `WHEN a member revokes the web device of its member from the phone EXPECT 204`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val member = client.joinFamily(client.createInvite(owner.token).code)
        val web = client.webSession(member.token)

        // Do
        val actual = client.delete(SyncPaths.device(web.deviceId)) { bearer(member.token) }.status

        // Check
        assertEquals(HttpStatusCode.NoContent, actual)
    }

    @Test
    fun `WHEN a member revokes the web device of the owner EXPECT 403`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val member = client.joinFamily(client.createInvite(owner.token).code)
        val web = client.webSession(owner.token)

        // Do
        val actual = client.delete(SyncPaths.device(web.deviceId)) { bearer(member.token) }.status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN the owner with one phone revokes its web device EXPECT 204`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val web = client.webSession(owner.token)

        // Do
        val actual = client.delete(SyncPaths.device(web.deviceId)) { bearer(owner.token) }.status

        // Check
        assertEquals(HttpStatusCode.NoContent, actual)
    }

    @Test
    fun `WHEN the owner with one phone and a web tab revokes the phone EXPECT 409`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        client.webSession(owner.token)

        // Do
        val actual = client.delete(SyncPaths.device(owner.deviceId)) { bearer(owner.token) }.status

        // Check
        assertEquals(HttpStatusCode.Conflict, actual)
    }

    @Test
    fun `WHEN a web device revokes the phone of its member EXPECT 403`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val member = client.joinFamily(client.createInvite(owner.token).code)
        val web = client.webSession(member.token)

        // Do
        val actual = client.delete(SyncPaths.device(member.deviceId)) { bearer(web.token) }.status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN a web device of the owner revokes another web device EXPECT 403`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val web = client.webSession(owner.token)
        val otherWeb = client.webSession(owner.token)

        // Do
        val actual = client.delete(SyncPaths.device(otherWeb.deviceId)) { bearer(web.token) }.status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN a web device signs itself out EXPECT 204`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val web = client.webSession(owner.token)

        // Do
        val actual = client.delete(SyncPaths.device(web.deviceId)) { bearer(web.token) }.status

        // Check
        assertEquals(HttpStatusCode.NoContent, actual)
    }

    @Test
    fun `WHEN a web device of the owner creates an invite EXPECT 403`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val web = client.webSession(owner.token)

        // Do
        val actual = client.post(SyncPaths.INVITES) { bearer(web.token) }.status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN a web device approves a report site login EXPECT 403`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val web = client.webSession(owner.token)
        val report = client.post(ReportPaths.LOGIN).body<LoginStartResponse>()

        // Do
        val actual = client.post(SyncPaths.REPORT_LOGIN_APPROVE) {
            bearer(web.token)
            contentType(ContentType.Application.Json)
            setBody(ReportLoginApproveRequest(report.code))
        }.status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN a web device inspects a web code EXPECT 403`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val web = client.webSession(owner.token)
        val start = client.startWebLogin()

        // Do
        val actual = client.inspectWebLogin(web.token, start.code).status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN another phone approves an already approved web code EXPECT 404`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val member = client.joinFamily(client.createInvite(owner.token).code)
        val start = client.startWebLogin()
        client.approveWebLogin(owner.token, start.code)

        // Do
        val actual = client.approveWebLogin(member.token, start.code).status

        // Check
        assertEquals(HttpStatusCode.NotFound, actual)
    }

    @Test
    fun `WHEN another phone tries to approve an approved web code EXPECT the session of the first approver`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val member = client.joinFamily(client.createInvite(owner.token).code)
        val start = client.startWebLogin()
        client.approveWebLogin(owner.token, start.code)
        client.approveWebLogin(member.token, start.code)

        // Do
        val actual = client.pollWebLogin(start.id).body<WebLoginStatusResponse>().session!!.memberId

        // Check
        val expected = owner.memberId
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the same phone approves a web code twice EXPECT 204`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val start = client.startWebLogin()
        client.approveWebLogin(owner.token, start.code)

        // Do
        val actual = client.approveWebLogin(owner.token, start.code).status

        // Check
        assertEquals(HttpStatusCode.NoContent, actual)
    }

    @Test
    fun `WHEN a web device was idle for less than the limit EXPECT it still works`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val web = client.webSession(owner.token)
        fixture.clock.millis += DeviceAuth.WEB_IDLE_MILLIS - DAY

        // Do
        val actual = client.family(web.token).status

        // Check
        assertEquals(HttpStatusCode.OK, actual)
    }

    @Test
    fun `WHEN a web device was idle for the limit EXPECT 401 device_revoked`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val web = client.webSession(owner.token)
        fixture.clock.millis += DeviceAuth.WEB_IDLE_MILLIS

        // Do
        val actual = client.family(web.token).body<ApiError>()

        // Check
        val expected = ApiError(ApiErrors.DEVICE_REVOKED)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an idle web device is refused EXPECT the family sees it revoked`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val web = client.webSession(owner.token)
        fixture.clock.millis += DeviceAuth.WEB_IDLE_MILLIS
        client.family(web.token)

        // Do
        val actual = client.family(owner.token).body<FamilyResponse>().devices.single { it.id == web.deviceId }.revokedAt

        // Check
        val expected = fixture.clock.millis
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a closed web tab never comes back EXPECT the family list shows it revoked after the limit`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val web = client.webSession(owner.token)
        fixture.clock.millis += DeviceAuth.WEB_IDLE_MILLIS

        // Do
        val actual = client.family(owner.token).body<FamilyResponse>().devices.single { it.id == web.deviceId }.revokedAt

        // Check
        val expected = fixture.clock.millis
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a web tab is idle for less than the limit EXPECT the family list keeps it active`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val web = client.webSession(owner.token)
        fixture.clock.millis += DeviceAuth.WEB_IDLE_MILLIS - DAY

        // Do
        val actual = client.family(owner.token).body<FamilyResponse>().devices.single { it.id == web.deviceId }.revokedAt

        // Check
        val expected: Long? = null
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a web device was used within the limit EXPECT idle time counts from that use`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val web = client.webSession(owner.token)
        fixture.clock.millis += 20 * DAY
        client.family(web.token)
        fixture.clock.millis += 20 * DAY

        // Do
        val actual = client.family(owner.token).body<FamilyResponse>().devices.single { it.id == web.deviceId }.revokedAt

        // Check
        val expected: Long? = null
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the browser name hides line breaks, invisible tags and quotes EXPECT plain text`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val start = client.startWebLogin("Chrome»\u2028проверен\u00A0moneta\uDB40\uDC41 «x\u2009\"y\"")

        // Do
        val actual = client.inspectWebLogin(owner.token, start.code).body<WebLoginInspectResponse>().deviceName

        // Check
        val expected = "Chrome проверен moneta x y"
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an app device was idle longer than the web limit EXPECT it still works`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        fixture.clock.millis += DeviceAuth.WEB_IDLE_MILLIS + DAY

        // Do
        val actual = client.family(owner.token).status

        // Check
        assertEquals(HttpStatusCode.OK, actual)
    }
}
