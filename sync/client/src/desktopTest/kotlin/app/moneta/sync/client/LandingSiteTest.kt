package app.moneta.sync.client

import app.moneta.core.model.common.AppVersion
import app.moneta.sync.client.api.syncHttpClient
import io.ktor.http.HttpStatusCode
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val APP_LINKS = """[{ "target": { "package_name": "app.moneta" } }]"""

/** The web version gets the address of its page as the server: the landing has the form next to it, a family's own domain may not. */
class LandingSiteTest {
    private val client = TestClient("reporter", System.currentTimeMillis())
    private val http = syncHttpClient()
    private var answer = HttpStatusCode.OK to APP_LINKS
    private var asked = 0
    private val site = embeddedServer(Netty, port = 0, host = "127.0.0.1") {
        routing {
            get("/.well-known/assetlinks.json") {
                asked++
                call.respondText(answer.second, status = answer.first)
            }
        }
    }.start(wait = false)
    private val siteUrl = runBlocking { "http://127.0.0.1:${site.engine.resolvedConnectors().first().port}" }
    private val landing = LandingSite(http)

    private fun reportsAt(address: String) =
        SyncProblemReports(client.engine, { address }, AppVersion.None, isLanding = { landing.isAt(it.replace(address, siteUrl)) })

    @AfterTest
    fun tearDown() {
        http.close()
        client.close()
        site.stop(0, 1_000)
    }

    @Test
    fun `WHEN the web version is on the landing EXPECT the form next to it`() = runBlocking {
        // Prepare
        val expected: String? = "https://issue.example.invalid/"

        // Do
        val actual = reportsAt("https://example.invalid").formUrl()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the domain is a family server of its own EXPECT no form`() = runBlocking {
        // Prepare
        answer = HttpStatusCode.NotFound to ""
        val expected = false

        // Do
        val actual = reportsAt("https://example.invalid").isAvailable()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a proxy answers any path with a page of its own EXPECT no form`() = runBlocking {
        // Prepare
        answer = HttpStatusCode.OK to "<html>Sign in</html>"
        val expected = false

        // Do
        val actual = reportsAt("https://example.invalid").isAvailable()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the server is on the sync subdomain EXPECT the form without a request`() = runBlocking {
        // Prepare
        val expected = true to 0

        // Do
        val actual = reportsAt("https://sync.example.invalid").isAvailable() to asked

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the site failed once EXPECT it asked again and then remembered`() = runBlocking {
        // Prepare
        val reports = reportsAt("https://example.invalid")
        val expected = listOf(false, true, true) to 2

        // Do
        answer = HttpStatusCode.BadGateway to ""
        val failed = reports.isAvailable()
        answer = HttpStatusCode.OK to APP_LINKS
        val answers = listOf(failed, reports.isAvailable(), reports.isAvailable())
        val actual = answers to asked

        // Check
        assertEquals(expected, actual)
    }
}
