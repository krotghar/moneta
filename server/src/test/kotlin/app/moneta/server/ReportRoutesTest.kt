package app.moneta.server

import app.moneta.server.report.CreateReportResponse
import app.moneta.server.report.ReportDto
import app.moneta.server.report.ReportPaths
import app.moneta.server.report.ReportsResponse
import app.moneta.server.report.ScreenshotDto
import app.moneta.server.report.VideoDto
import app.moneta.server.report.LoginStartResponse
import app.moneta.server.report.LoginStatusResponse
import app.moneta.server.report.ReportLinks
import app.moneta.server.auth.CodeLogins
import app.moneta.server.report.ReportSessions
import app.moneta.server.report.WhoamiResponse
import app.moneta.sync.protocol.api.ReportLoginApproveRequest
import app.moneta.sync.protocol.api.SyncJson
import app.moneta.sync.protocol.api.ReportLinkResponse
import app.moneta.sync.protocol.api.SyncPaths
import app.moneta.sync.protocol.api.SyncHeaders
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.OutgoingContent
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeFully
import java.io.File
import io.ktor.server.testing.testApplication
import java.util.Base64
import kotlin.test.Test
import app.moneta.server.auth.TokenGenerator
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
private val pngBase64 = Base64.getEncoder().encodeToString(png)
private val textBase64 = Base64.getEncoder().encodeToString("not an image".toByteArray())
// Настоящая сигнатура PNG и на байт больше лимита: отказ должен прийти именно из-за размера.
private val oversizedBase64 = Base64.getEncoder().encodeToString(png.copyOf(1_500_001))
private const val fullReport =
    """{"what":" Не сохраняется операция ","steps":"Открыть форму","appVersion":"0.2.0","reporter":"Подделка"}"""

private suspend fun HttpClient.postReport(code: String, body: String): HttpResponse = post(ReportPaths.REPORTS) {
    header(ReportPaths.CODE_HEADER, code)
    contentType(ContentType.Application.Json)
    setBody(body)
}

private suspend fun HttpClient.postLinked(token: String, body: String): HttpResponse = post(ReportPaths.REPORTS) {
    header(ReportPaths.TOKEN_HEADER, token)
    contentType(ContentType.Application.Json)
    setBody(body)
}

private suspend fun HttpClient.reportLink(deviceToken: String): ReportLinkResponse =
    post(SyncPaths.REPORT_LINK) { bearer(deviceToken) }.body()

private suspend fun HttpClient.postReport(header: String, value: String, body: String): HttpResponse = post(ReportPaths.REPORTS) {
    header(header, value)
    contentType(ContentType.Application.Json)
    setBody(body)
}

private suspend fun HttpClient.startLogin(): LoginStartResponse = post(ReportPaths.LOGIN).body()

private suspend fun HttpClient.approveLogin(deviceToken: String, request: ReportLoginApproveRequest): HttpResponse =
    post(SyncPaths.REPORT_LOGIN_APPROVE) {
        bearer(deviceToken)
        contentType(ContentType.Application.Json)
        setBody(SyncJson.encodeToString(ReportLoginApproveRequest.serializer(), request))
    }

/** Полный вход на сайт: запрос, подтверждение устройством, забор входа. */
private suspend fun HttpClient.signIn(deviceToken: String): String {
    val start = startLogin()
    approveLogin(deviceToken, ReportLoginApproveRequest(start.code))
    return get("/v1/reports/login/${start.id}").body<LoginStatusResponse>().session.orEmpty()
}

internal suspend fun HttpClient.listReports(secret: String, since: Long? = null): HttpResponse =
    get(ReportPaths.REPORTS + (since?.let { "?since=$it" } ?: "")) { header(SyncHeaders.BOOTSTRAP_SECRET, secret) }

private val mp4Head = byteArrayOf(0, 0, 0, 0x18, 0x66, 0x74, 0x79, 0x70, 0x69, 0x73, 0x6F, 0x6D, 0, 0, 2, 0)
internal fun mp4(size: Int): ByteArray = mp4Head.copyOf(size)

private const val multipartBoundary = "test-boundary"

internal class Clip(val type: String, val bytes: ByteArray)

private fun multipartBody(reportJson: String?, clips: List<Clip>, reportAsFile: Boolean = true): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    fun text(value: String) = out.write(value.toByteArray())
    if (reportJson != null) {
        val file = if (reportAsFile) "; filename=\"report.json\"\r\nContent-Type: application/json" else ""
        text("--$multipartBoundary\r\nContent-Disposition: form-data; name=\"report\"$file\r\n\r\n$reportJson\r\n")
    }
    clips.forEach {
        text("--$multipartBoundary\r\nContent-Disposition: form-data; name=\"video\"; filename=\"rec.mp4\"\r\nContent-Type: ${it.type}\r\n\r\n")
        out.write(it.bytes)
        text("\r\n")
    }
    text("--$multipartBoundary--\r\n")
    return out.toByteArray()
}

/** Multipart-отчёт; [chunked] — без Content-Length, как стрим неизвестной длины. */
internal suspend fun HttpClient.postMultipart(
    header: String,
    value: String,
    reportJson: String?,
    clips: List<Clip>,
    chunked: Boolean = false,
    reportAsFile: Boolean = true,
): HttpResponse {
    val body = multipartBody(reportJson, clips, reportAsFile)
    val type = ContentType.MultiPart.FormData.withParameter("boundary", multipartBoundary)
    return post(ReportPaths.REPORTS) {
        header(header, value)
        if (chunked) {
            setBody(
                object : OutgoingContent.WriteChannelContent() {
                    override val contentType = type
                    override suspend fun writeTo(channel: ByteWriteChannel) = channel.writeFully(body)
                },
            )
        } else {
            setBody(ByteArrayContent(body, type))
        }
    }
}

private fun java.nio.file.Path.fileNames(): List<String> = File(toString()).list().orEmpty().sorted()

internal suspend fun HttpClient.readVideo(secret: String, id: Long): HttpResponse =
    get("/v1/reports/$id/videos/1") { header(SyncHeaders.BOOTSTRAP_SECRET, secret) }

class ReportRoutesTest {

    @Test
    fun `WHEN report codes are not configured EXPECT an empty code is rejected`() = testApplication {
        // Prepare
        val fixture = ServerFixture(reportCode = null)
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.postReport("", fullReport).status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN posting with a wrong code EXPECT 403`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.postReport("wrong", fullReport).status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN posting a report EXPECT the reader gets it with trimmed fields, code owner and screenshot`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val body = fullReport.dropLast(1) + ""","screenshots":["$pngBase64"]}"""
        val id = client.postReport(fixture.reportCode!!, body).body<CreateReportResponse>().id

        // Do
        val actual = client.listReports(fixture.bootstrapSecret).body<ReportsResponse>()

        // Check
        val expected = ReportsResponse(
            listOf(
                ReportDto(
                    id, fixture.clock.millis, "Не сохраняется операция", "Открыть форму", "0.2.0", fixture.reporterName,
                    listOf(ScreenshotDto(1, "image/png", png.size)),
                ),
            ),
        )
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN downloading a screenshot EXPECT the original bytes`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val id = client.postReport(fixture.reportCode!!, """{"what":"x","screenshots":["$pngBase64"]}""")
            .body<CreateReportResponse>().id

        // Do
        val actual = client.get("/v1/reports/$id/screenshots/1") { header(SyncHeaders.BOOTSTRAP_SECRET, fixture.bootstrapSecret) }
            .bodyAsBytes()

        // Check
        assertContentEquals(png, actual)
    }

    @Test
    fun `WHEN listing since a report id EXPECT only later reports`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val first = client.postReport(fixture.reportCode!!, """{"what":"first"}""").body<CreateReportResponse>().id
        client.postReport(fixture.reportCode!!, """{"what":"second"}""")

        // Do
        val actual = client.listReports(fixture.bootstrapSecret, since = first).body<ReportsResponse>().reports.map { it.what }

        // Check
        val expected = listOf("second")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN listing with a wrong bootstrap secret EXPECT 403`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.listReports("wrong").status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN listing with a report code instead of the bootstrap secret EXPECT 403`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.listReports(fixture.reportCode!!).status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN description is blank EXPECT 400`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.postReport(fixture.reportCode!!, """{"what":"   "}""").status

        // Check
        assertEquals(HttpStatusCode.BadRequest, actual)
    }

    @Test
    fun `WHEN sending four screenshots EXPECT 400`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val shots = List(4) { "\"$pngBase64\"" }.joinToString(",")

        // Do
        val actual = client.postReport(fixture.reportCode!!, """{"what":"x","screenshots":[$shots]}""").status

        // Check
        assertEquals(HttpStatusCode.BadRequest, actual)
    }

    @Test
    fun `WHEN a screenshot is not an image EXPECT 400`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.postReport(fixture.reportCode!!, """{"what":"x","screenshots":["$textBase64"]}""").status

        // Check
        assertEquals(HttpStatusCode.BadRequest, actual)
    }

    @Test
    fun `WHEN a screenshot is one byte over the limit EXPECT 413`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.postReport(fixture.reportCode!!, """{"what":"x","screenshots":["$oversizedBase64"]}""").status

        // Check
        assertEquals(HttpStatusCode.PayloadTooLarge, actual)
    }

    @Test
    fun `WHEN bootstrap secret is not configured EXPECT reading is 404`() = testApplication {
        // Prepare
        val fixture = ServerFixture(bootstrapSecret = "")
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.listReports(fixture.bootstrapSecret).status

        // Check
        assertEquals(HttpStatusCode.NotFound, actual)
    }

    @Test
    fun `WHEN wrong bootstrap secrets exceed the limit EXPECT 429`() = testApplication {
        // Prepare
        val fixture = ServerFixture(rateLimitPerMinute = 1)
        application { module(fixture.deps) }
        val client = jsonClient()
        client.listReports("wrong")

        // Do
        val actual = client.listReports("wrong").status

        // Check
        assertEquals(HttpStatusCode.TooManyRequests, actual)
    }

    @Test
    fun `WHEN the right bootstrap secret reads often EXPECT no limit`() = testApplication {
        // Prepare
        val fixture = ServerFixture(rateLimitPerMinute = 1)
        application { module(fixture.deps) }
        val client = jsonClient()
        client.listReports("wrong")
        client.listReports("wrong")

        // Do
        val actual = (1..3).map { client.listReports(fixture.bootstrapSecret).status }

        // Check
        val expected = List(3) { HttpStatusCode.OK }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN wrong codes exceed the limit EXPECT 429`() = testApplication {
        // Prepare
        val fixture = ServerFixture(reportFailedAttemptsPerHour = 1)
        application { module(fixture.deps) }
        val client = jsonClient()
        client.postReport("wrong", """{"what":"x"}""")

        // Do
        val actual = client.postReport("wrong", """{"what":"y"}""").status

        // Check
        assertEquals(HttpStatusCode.TooManyRequests, actual)
    }

    @Test
    fun `WHEN wrong codes exhausted the limit EXPECT the right code still posts`() = testApplication {
        // Prepare
        val fixture = ServerFixture(reportFailedAttemptsPerHour = 1)
        application { module(fixture.deps) }
        val client = jsonClient()
        client.postReport("wrong", """{"what":"x"}""")
        client.postReport("wrong", """{"what":"x"}""")

        // Do
        val actual = (1..3).map { client.postReport(fixture.reportCode!!, """{"what":"y"}""").status }

        // Check
        val expected = List(3) { HttpStatusCode.Created }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deleting a report EXPECT it and its screenshots are gone`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val id = client.postReport(fixture.reportCode!!, """{"what":"x","screenshots":["$pngBase64"]}""")
            .body<CreateReportResponse>().id
        client.delete("/v1/reports/$id") { header(SyncHeaders.BOOTSTRAP_SECRET, fixture.bootstrapSecret) }

        // Do
        val actual = client.get("/v1/reports/$id/screenshots/1") { header(SyncHeaders.BOOTSTRAP_SECRET, fixture.bootstrapSecret) }
            .status

        // Check
        assertEquals(HttpStatusCode.NotFound, actual)
    }

    @Test
    fun `WHEN requesting a report link without a device token EXPECT 401`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.post(SyncPaths.REPORT_LINK).status

        // Check
        assertEquals(HttpStatusCode.Unauthorized, actual)
    }

    @Test
    fun `WHEN asking whoami with a report link EXPECT member and device names`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val link = client.reportLink(client.createFamily(fixture.bootstrapSecret, memberName = "Мама").token)

        // Do
        val actual = client.get(ReportPaths.WHOAMI) { header(ReportPaths.TOKEN_HEADER, link.token) }.body<WhoamiResponse>()

        // Check
        val expected = WhoamiResponse("Мама (Phone)")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN posting with a report link EXPECT the report is signed by the member and device`() = testApplication {
        // Prepare
        val fixture = ServerFixture(reportCode = null)
        application { module(fixture.deps) }
        val client = jsonClient()
        val link = client.reportLink(client.createFamily(fixture.bootstrapSecret, memberName = "Мама").token)
        client.postLinked(link.token, fullReport)

        // Do
        val actual = client.listReports(fixture.bootstrapSecret).body<ReportsResponse>().reports.map { it.reporter }

        // Check
        val expected = listOf("Мама (Phone)")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a report link was used once EXPECT the second report is rejected`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val link = client.reportLink(client.createFamily(fixture.bootstrapSecret).token)
        client.postLinked(link.token, """{"what":"first"}""")

        // Do
        val actual = client.postLinked(link.token, """{"what":"second"}""").status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN a linked report fails validation EXPECT the link still works`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val link = client.reportLink(client.createFamily(fixture.bootstrapSecret).token)
        client.postLinked(link.token, """{"what":"  "}""")

        // Do
        val actual = client.postLinked(link.token, """{"what":"x"}""").status

        // Check
        assertEquals(HttpStatusCode.Created, actual)
    }

    @Test
    fun `WHEN a report link is older than 30 minutes EXPECT 403`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val link = client.reportLink(client.createFamily(fixture.bootstrapSecret).token)
        fixture.clock.millis += 30 * 60_000L

        // Do
        val actual = client.get(ReportPaths.WHOAMI) { header(ReportPaths.TOKEN_HEADER, link.token) }.status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN posting with an unknown report link EXPECT 403`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.postLinked("rl_unknown", fullReport).status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN wrong report links exceed the limit EXPECT 429`() = testApplication {
        // Prepare
        val fixture = ServerFixture(reportFailedAttemptsPerHour = 1)
        application { module(fixture.deps) }
        val client = jsonClient()
        client.postLinked("rl_wrong", """{"what":"x"}""")

        // Do
        val actual = client.postLinked("rl_wrong", """{"what":"y"}""").status

        // Check
        assertEquals(HttpStatusCode.TooManyRequests, actual)
    }

    @Test
    fun `WHEN wrong links exhausted the limit EXPECT a valid link still posts`() = testApplication {
        // Prepare
        val fixture = ServerFixture(reportFailedAttemptsPerHour = 1)
        application { module(fixture.deps) }
        val client = jsonClient()
        val link = client.reportLink(client.createFamily(fixture.bootstrapSecret).token)
        client.postLinked("rl_wrong", """{"what":"x"}""")
        client.postLinked("rl_wrong", """{"what":"x"}""")

        // Do
        val actual = client.postLinked(link.token, """{"what":"y"}""").status

        // Check
        assertEquals(HttpStatusCode.Created, actual)
    }

    @Test
    fun `WHEN a device asks for more links than allowed EXPECT the oldest stops working`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val token = client.createFamily(fixture.bootstrapSecret).token
        val first = client.reportLink(token)
        repeat(ReportLinks.MAX_PER_DEVICE) {
            fixture.clock.millis += 1
            client.reportLink(token)
        }

        // Do
        val actual = client.get(ReportPaths.WHOAMI) { header(ReportPaths.TOKEN_HEADER, first.token) }.status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN a sign-in request is not approved yet EXPECT pending`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val start = client.startLogin()

        // Do
        val actual = client.get("/v1/reports/login/${start.id}").body<LoginStatusResponse>()

        // Check
        val expected = LoginStatusResponse(LoginStatusResponse.PENDING)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a device approves a sign-in by code EXPECT the site gets the reporter`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val device = client.createFamily(fixture.bootstrapSecret, memberName = "Мама").token
        val start = client.startLogin()
        client.approveLogin(device, ReportLoginApproveRequest(start.code.lowercase()))

        // Do
        val actual = client.get("/v1/reports/login/${start.id}").body<LoginStatusResponse>().reporter

        // Check
        val expected = "Мама (Phone)"
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the approved sign-in was already taken EXPECT 404`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val device = client.createFamily(fixture.bootstrapSecret).token
        val start = client.startLogin()
        client.approveLogin(device, ReportLoginApproveRequest(start.code))
        client.get("/v1/reports/login/${start.id}")

        // Do
        val actual = client.get("/v1/reports/login/${start.id}").status

        // Check
        assertEquals(HttpStatusCode.NotFound, actual)
    }

    @Test
    fun `WHEN approving an unknown code EXPECT 404`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val device = client.createFamily(fixture.bootstrapSecret).token
        client.startLogin()

        // Do
        val actual = client.approveLogin(device, ReportLoginApproveRequest("ZZZZZZ")).status

        // Check
        assertEquals(HttpStatusCode.NotFound, actual)
    }

    @Test
    fun `WHEN approving without a device token EXPECT 401`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val start = client.startLogin()

        // Do
        val actual = client.post(SyncPaths.REPORT_LOGIN_APPROVE) {
            contentType(ContentType.Application.Json)
            setBody("""{"code":"${start.code}"}""")
        }.status

        // Check
        assertEquals(HttpStatusCode.Unauthorized, actual)
    }

    @Test
    fun `WHEN a sign-in request is older than 10 minutes EXPECT approval fails`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val device = client.createFamily(fixture.bootstrapSecret).token
        val start = client.startLogin()
        fixture.clock.millis += CodeLogins.TTL_MILLIS

        // Do
        val actual = client.approveLogin(device, ReportLoginApproveRequest(start.code)).status

        // Check
        assertEquals(HttpStatusCode.NotFound, actual)
    }

    @Test
    fun `WHEN posting with a site session EXPECT the report is signed by the device`() = testApplication {
        // Prepare
        val fixture = ServerFixture(reportCode = null)
        application { module(fixture.deps) }
        val client = jsonClient()
        val session = client.signIn(client.createFamily(fixture.bootstrapSecret, memberName = "Мама").token)
        client.postReport(ReportPaths.SESSION_HEADER, session, """{"what":"x"}""")
        client.postReport(ReportPaths.SESSION_HEADER, session, """{"what":"y"}""")

        // Do
        val actual = client.listReports(fixture.bootstrapSecret).body<ReportsResponse>().reports.map { it.reporter }

        // Check
        val expected = listOf("Мама (Phone)", "Мама (Phone)")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the signed-in device is revoked EXPECT the session stops working`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val owner = client.createFamily(fixture.bootstrapSecret)
        val member = client.joinFamily(client.createInvite(owner.token).code)
        val session = client.signIn(member.token)
        client.delete(SyncPaths.device(member.deviceId)) { bearer(owner.token) }

        // Do
        val actual = client.get(ReportPaths.WHOAMI) { header(ReportPaths.SESSION_HEADER, session) }.status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN a session is tampered with EXPECT 403`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val session = client.signIn(client.createFamily(fixture.bootstrapSecret).token)
        val tampered = session.dropLast(2) + if (session.endsWith("AA")) "BB" else "AA"

        // Do
        val actual = client.get(ReportPaths.WHOAMI) { header(ReportPaths.SESSION_HEADER, tampered) }.status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN a session is older than a day EXPECT whoami renews it`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val session = client.signIn(client.createFamily(fixture.bootstrapSecret).token)
        fixture.clock.millis += ReportSessions.REFRESH_AFTER_MILLIS + 1

        // Do
        val renewed = client.get(ReportPaths.WHOAMI) { header(ReportPaths.SESSION_HEADER, session) }.body<WhoamiResponse>().session
        fixture.clock.millis += ReportSessions.TTL_MILLIS - ReportSessions.REFRESH_AFTER_MILLIS
        val actual = client.get(ReportPaths.WHOAMI) { header(ReportPaths.SESSION_HEADER, renewed.orEmpty()) }.status

        // Check
        assertEquals(HttpStatusCode.OK, actual)
    }

    @Test
    fun `WHEN a session is older than 90 days EXPECT 403`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val session = client.signIn(client.createFamily(fixture.bootstrapSecret).token)
        fixture.clock.millis += ReportSessions.TTL_MILLIS

        // Do
        val actual = client.get(ReportPaths.WHOAMI) { header(ReportPaths.SESSION_HEADER, session) }.status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }

    @Test
    fun `WHEN two reports race with one link EXPECT exactly one accepted`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val link = client.reportLink(client.createFamily(fixture.bootstrapSecret).token)

        // Do
        val actual = coroutineScope {
            listOf(
                async { client.postLinked(link.token, """{"what":"first"}""").status },
                async { client.postLinked(link.token, """{"what":"second"}""").status },
            ).awaitAll().map { it.value }.sorted()
        }

        // Check
        val expected = listOf(HttpStatusCode.Created.value, HttpStatusCode.Forbidden.value)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the server holds the most links EXPECT no new link`() {
        // Prepare
        val links = ReportLinks(TestClock(), TokenGenerator(), maxTotal = 1)
        links.issue("Мама (Phone)", UUID.randomUUID())

        // Do
        val actual = links.issue("Папа (Tablet)", UUID.randomUUID())

        // Check
        val expected: ReportLinkResponse? = null
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the server holds the most sign-in requests EXPECT no new request`() {
        // Prepare
        val logins = CodeLogins<Unit>(TestClock(), maxPending = 1)
        logins.start(Unit)

        // Do
        val actual = logins.start(Unit)

        // Check
        val expected: CodeLogins.Start? = null
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN posting a report with a video EXPECT the list has it and the download returns the bytes`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val video = mp4(2_000)
        val id = client.postMultipart(ReportPaths.CODE_HEADER, fixture.reportCode!!, """{"what":"x"}""", listOf(Clip("video/mp4", video)))
            .body<CreateReportResponse>().id

        // Do
        val actualList = client.listReports(fixture.bootstrapSecret).body<ReportsResponse>().reports.single().videos
        val actualBytes = client.readVideo(fixture.bootstrapSecret, id).bodyAsBytes()

        // Check
        assertEquals(listOf(VideoDto(1, "video/mp4", video.size.toLong())), actualList)
        assertContentEquals(video, actualBytes)
    }

    @Test
    fun `WHEN a video is bigger than the plain body limit EXPECT 201`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.postMultipart(
            ReportPaths.CODE_HEADER, fixture.reportCode!!, """{"what":"x"}""", listOf(Clip("video/mp4", mp4(10 * 1024 * 1024))),
        ).status

        // Check
        assertEquals(HttpStatusCode.Created, actual)
    }

    @Test
    fun `WHEN an old client posts JSON without a video EXPECT the report has no videos`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        client.postReport(fixture.reportCode!!, """{"what":"x"}""")

        // Do
        val actual = client.listReports(fixture.bootstrapSecret).body<ReportsResponse>().reports.single().videos

        // Check
        assertEquals(emptyList(), actual)
    }

    @Test
    fun `WHEN a chunked video is one byte over the limit EXPECT 413 and no report and no files`() = testApplication {
        // Prepare
        val fixture = ServerFixture(reportVideoMaxBytes = 1000)
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val status = client.postMultipart(
            ReportPaths.CODE_HEADER, fixture.reportCode!!, """{"what":"x"}""", listOf(Clip("video/mp4", mp4(1001))), chunked = true,
        ).status

        // Check
        val actual = Triple(
            status,
            client.listReports(fixture.bootstrapSecret).body<ReportsResponse>().reports,
            fixture.filesDir.fileNames(),
        )
        assertEquals(Triple(HttpStatusCode.PayloadTooLarge, emptyList<ReportDto>(), emptyList<String>()), actual)
    }

    @Test
    fun `WHEN a video is exactly at the limit EXPECT 201`() = testApplication {
        // Prepare
        val fixture = ServerFixture(reportVideoMaxBytes = 1000)
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.postMultipart(
            ReportPaths.CODE_HEADER, fixture.reportCode!!, """{"what":"x"}""", listOf(Clip("video/mp4", mp4(1000))), chunked = true,
        ).status

        // Check
        assertEquals(HttpStatusCode.Created, actual)
    }

    @Test
    fun `WHEN the video part is declared as an image EXPECT 400`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.postMultipart(
            ReportPaths.CODE_HEADER, fixture.reportCode!!, """{"what":"x"}""", listOf(Clip("image/png", mp4(100))),
        ).status

        // Check
        assertEquals(HttpStatusCode.BadRequest, actual)
    }

    @Test
    fun `WHEN the video part has video type but not video bytes EXPECT 400 and no files`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val status = client.postMultipart(
            ReportPaths.CODE_HEADER, fixture.reportCode!!, """{"what":"x"}""", listOf(Clip("video/mp4", ByteArray(100) { 7 })),
        ).status

        // Check
        val actual = status to fixture.filesDir.fileNames()
        assertEquals(HttpStatusCode.BadRequest to emptyList<String>(), actual)
    }

    @Test
    fun `WHEN posting two videos EXPECT 400 and no files`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val status = client.postMultipart(
            ReportPaths.CODE_HEADER, fixture.reportCode!!, """{"what":"x"}""",
            listOf(Clip("video/mp4", mp4(100)), Clip("video/mp4", mp4(100))),
        ).status

        // Check
        val actual = status to fixture.filesDir.fileNames()
        assertEquals(HttpStatusCode.BadRequest to emptyList<String>(), actual)
    }

    @Test
    fun `WHEN a video comes without the report part EXPECT 400 and no files`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val status = client.postMultipart(ReportPaths.CODE_HEADER, fixture.reportCode!!, null, listOf(Clip("video/mp4", mp4(100)))).status

        // Check
        val actual = status to fixture.filesDir.fileNames()
        assertEquals(HttpStatusCode.BadRequest to emptyList<String>(), actual)
    }

    @Test
    fun `WHEN a plain text report part is over 8 MiB EXPECT 413 and no files`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val bigReport = """{"what":"x","steps":"${"a".repeat(8 * 1024 * 1024)}"}"""

        // Do
        val status = client.postMultipart(
            ReportPaths.CODE_HEADER, fixture.reportCode!!, bigReport, listOf(Clip("video/mp4", mp4(100))), reportAsFile = false,
        ).status

        // Check
        val actual = status to fixture.filesDir.fileNames()
        assertEquals(HttpStatusCode.PayloadTooLarge to emptyList<String>(), actual)
    }

    @Test
    fun `WHEN the video directory is not writable EXPECT 500 and no files`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        File(fixture.filesDir.toString()).setWritable(false)

        // Do
        val status = client.postMultipart(ReportPaths.CODE_HEADER, fixture.reportCode!!, """{"what":"x"}""", listOf(Clip("video/mp4", mp4(100)))).status

        // Check
        val actual = status to fixture.filesDir.fileNames()
        assertEquals(HttpStatusCode.InternalServerError to emptyList<String>(), actual)
    }

    @Test
    fun `WHEN the report part is over 8 MiB EXPECT 413`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val bigReport = """{"what":"x","steps":"${"a".repeat(8 * 1024 * 1024)}"}"""

        // Do
        val actual = client.postMultipart(ReportPaths.CODE_HEADER, fixture.reportCode!!, bigReport, listOf(Clip("video/mp4", mp4(100)))).status

        // Check
        assertEquals(HttpStatusCode.PayloadTooLarge, actual)
    }

    @Test
    fun `WHEN a linked report has a too large video EXPECT the same link still sends a JSON report`() = testApplication {
        // Prepare
        val fixture = ServerFixture(reportVideoMaxBytes = 1000)
        application { module(fixture.deps) }
        val client = jsonClient()
        val link = client.reportLink(client.createFamily(fixture.bootstrapSecret).token)
        client.postMultipart(ReportPaths.TOKEN_HEADER, link.token, """{"what":"x"}""", listOf(Clip("video/mp4", mp4(1001))), chunked = true)

        // Do
        val actual = client.postLinked(link.token, """{"what":"x"}""").status

        // Check
        assertEquals(HttpStatusCode.Created, actual)
    }

    @Test
    fun `WHEN deleting a report with a video EXPECT the download is 404 and the file is gone`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val id = client.postMultipart(ReportPaths.CODE_HEADER, fixture.reportCode!!, """{"what":"x"}""", listOf(Clip("video/mp4", mp4(100))))
            .body<CreateReportResponse>().id
        client.delete("/v1/reports/$id") { header(SyncHeaders.BOOTSTRAP_SECRET, fixture.bootstrapSecret) }

        // Do
        val status = client.readVideo(fixture.bootstrapSecret, id).status

        // Check
        val actual = status to fixture.filesDir.fileNames()
        assertEquals(HttpStatusCode.NotFound to emptyList<String>(), actual)
    }

    @Test
    fun `WHEN downloading a video without the bootstrap secret EXPECT 403`() = testApplication {
        // Prepare
        val fixture = ServerFixture()
        application { module(fixture.deps) }
        val client = jsonClient()
        val id = client.postMultipart(ReportPaths.CODE_HEADER, fixture.reportCode!!, """{"what":"x"}""", listOf(Clip("video/mp4", mp4(100))))
            .body<CreateReportResponse>().id

        // Do
        val actual = client.readVideo("wrong", id).status

        // Check
        assertEquals(HttpStatusCode.Forbidden, actual)
    }
}
