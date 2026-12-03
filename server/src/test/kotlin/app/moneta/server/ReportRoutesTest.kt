package app.moneta.server

import app.moneta.server.report.CreateReportResponse
import app.moneta.server.report.ReportDto
import app.moneta.server.report.ReportPaths
import app.moneta.server.report.ReportsResponse
import app.moneta.server.report.ScreenshotDto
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
import io.ktor.server.testing.testApplication
import java.util.Base64
import kotlin.test.Test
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

private suspend fun HttpClient.listReports(secret: String, since: Long? = null): HttpResponse =
    get(ReportPaths.REPORTS + (since?.let { "?since=$it" } ?: "")) { header(SyncHeaders.BOOTSTRAP_SECRET, secret) }

class ReportRoutesTest {

    @Test
    fun `WHEN report codes are not configured EXPECT 404`() = testApplication {
        // Prepare
        val fixture = ServerFixture(reportCode = null)
        application { module(fixture.deps) }
        val client = jsonClient()

        // Do
        val actual = client.postReport("", fullReport).status

        // Check
        assertEquals(HttpStatusCode.NotFound, actual)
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
    fun `WHEN report codes are not configured EXPECT reading is 404 too`() = testApplication {
        // Prepare
        val fixture = ServerFixture(reportCode = null)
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
}
