package app.moneta.sync.client

import app.moneta.core.model.common.AppVersion
import app.moneta.core.model.common.SignInResult
import app.moneta.core.model.common.SyncServerAddress
import app.moneta.server.report.LoginStartResponse
import app.moneta.server.report.LoginStatusResponse
import app.moneta.sync.protocol.api.SyncJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.milliseconds
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The «Сообщить о проблеме» form address and the report-site sign-in against a real server. */
class SyncProblemReportsTest {
    private val server = TestServer()
    private val client = TestClient("reporter", System.currentTimeMillis())
    private val http = HttpClient(OkHttp)
    private val reports = SyncProblemReports(client.engine, SyncServerAddress { server.url }, AppVersion { "0.2.1" })

    @AfterTest
    fun tearDown() {
        http.close()
        client.close()
        server.close()
    }

    private fun String.withoutToken(): String = replace(Regex("t=rl_[A-Za-z0-9_-]+"), "t=<link>")

    private suspend fun startSignIn(): LoginStartResponse =
        SyncJson.decodeFromString(LoginStartResponse.serializer(), http.post(server.url + "/v1/reports/login").bodyAsText())

    @Test
    fun `WHEN the device is in a family EXPECT the form url carries a signed link and the version`() = runBlocking {
        // Prepare
        client.engine.createFamily(server.url, server.secret, "Family", "Мама", "Pixel")

        // Do
        val actual = reports.formUrl()?.withoutToken()

        // Check
        val expected = "http://issue.localhost/#t=<link>&v=0.2.1"
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the device is not in a family EXPECT the form url without a link`() = runBlocking {
        // Prepare
        val expected = "http://issue.localhost/#v=0.2.1"

        // Do
        val actual = reports.formUrl()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the server is unreachable EXPECT the form url without a link`() = runBlocking {
        // Prepare
        client.engine.createFamily(server.url, server.secret, "Family", "Мама", "Pixel")
        server.close()

        // Do
        val actual = reports.formUrl()

        // Check
        val expected = "http://issue.localhost/#v=0.2.1"
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the device is in a family EXPECT identity is member and device`() = runBlocking {
        // Prepare
        client.engine.createFamily(server.url, server.secret, "Family", "Мама", "Pixel")

        // Do
        val actual = reports.identity()

        // Check
        val expected = "Мама (Pixel)"
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the device approves a site sign-in by code EXPECT the site receives the session`() = runBlocking {
        // Prepare
        client.engine.createFamily(server.url, server.secret, "Family", "Мама", "Pixel")
        val start = startSignIn()
        reports.approveSignIn(start.code)

        // Do
        val status = http.get(server.url + "/v1/reports/login/" + start.id).bodyAsText()
        val actual = SyncJson.decodeFromString(LoginStatusResponse.serializer(), status).reporter

        // Check
        val expected = "Мама (Pixel)"
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the code is unknown EXPECT not found`() = runBlocking {
        // Prepare
        client.engine.createFamily(server.url, server.secret, "Family", "Мама", "Pixel")
        startSignIn()

        // Do
        val actual = reports.approveSignIn("ZZZZZZ")

        // Check
        assertEquals(SignInResult.NotFound, actual)
    }

    @Test
    fun `WHEN the device is not in a family EXPECT sign-in is refused`() = runBlocking {
        // Prepare
        val start = startSignIn()

        // Do
        val actual = reports.approveSignIn(start.code)

        // Check
        assertEquals(SignInResult.NotInFamily, actual)
    }

    @Test
    fun `WHEN the server accepts but never answers EXPECT the form opens without a link in time`() = runBlocking {
        // Prepare
        client.engine.createFamily(server.url, server.secret, "Family", "Мама", "Pixel")
        val port = server.url.substringAfterLast(':').toInt()
        server.close()
        val silent = ServerSocket()
        silent.reuseAddress = true
        silent.bind(InetSocketAddress("127.0.0.1", port))
        val held = mutableListOf<Socket>()
        val acceptor = thread(isDaemon = true) { runCatching { while (true) held += silent.accept() } }
        val quick = SyncProblemReports(client.engine, SyncServerAddress { server.url }, AppVersion { "0.2.1" }, linkTimeout = 300.milliseconds)

        // Do
        val started = System.nanoTime()
        val url = quick.formUrl()
        val tookMillis = (System.nanoTime() - started) / 1_000_000
        silent.close()
        acceptor.join(1_000)

        // Check
        val expected = "http://issue.localhost/#v=0.2.1" to true
        assertEquals(expected, url to (tookMillis < 3_000))
    }
}
