package app.moneytracker.imports.zenmoney.api

import app.moneytracker.imports.zenmoney.dto.ZenAmount
import app.moneytracker.imports.zenmoney.model.ZenmoneyFetchError
import app.moneytracker.imports.zenmoney.model.ZenmoneyToken
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Clock
import kotlin.time.Instant

private val syntheticToken = ZenmoneyToken("synthetic")

private val fixedClock = object : Clock {
    override fun now(): Instant = Instant.fromEpochSeconds(1_700_000_000)
}

private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

private const val EMPTY_DIFF_RESPONSE = """{"serverTimestamp": 1700000001}"""

class ZenmoneyApiClientTest {

    @Test
    fun `WHEN diff fetched EXPECT body is empty diff with only the two timestamps`() = runTest {
        // Prepare
        var request: HttpRequestData? = null
        val engine = MockEngine { data ->
            request = data
            respond(EMPTY_DIFF_RESPONSE, HttpStatusCode.OK, jsonHeaders)
        }
        val client = ZenmoneyApiClient(HttpClient(engine), fixedClock)

        // Do
        client.fetchFullDiff(syntheticToken)

        // Check
        val expected = """{"currentClientTimestamp":1700000000,"serverTimestamp":0}"""
        val actual = (request!!.body as TextContent).text
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN diff fetched EXPECT POST to v8 diff path`() = runTest {
        // Prepare
        var request: HttpRequestData? = null
        val engine = MockEngine { data ->
            request = data
            respond(EMPTY_DIFF_RESPONSE, HttpStatusCode.OK, jsonHeaders)
        }
        val client = ZenmoneyApiClient(HttpClient(engine), fixedClock)

        // Do
        client.fetchFullDiff(syntheticToken)

        // Check
        val expected = "POST /v8/diff/"
        val actual = "${request!!.method.value} ${request.url.encodedPath}"
        assertEquals(expected, actual)
        assertEquals(HttpMethod.Post, request.method)
    }

    @Test
    fun `WHEN diff fetched EXPECT bearer authorization header`() = runTest {
        // Prepare
        var request: HttpRequestData? = null
        val engine = MockEngine { data ->
            request = data
            respond(EMPTY_DIFF_RESPONSE, HttpStatusCode.OK, jsonHeaders)
        }
        val client = ZenmoneyApiClient(HttpClient(engine), fixedClock)

        // Do
        client.fetchFullDiff(syntheticToken)

        // Check
        val expected = "Bearer" + " synthetic"
        val actual = request!!.headers[HttpHeaders.Authorization]
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server answers 401 EXPECT Unauthorized`() = runTest {
        // Prepare
        val engine = MockEngine { respondError(HttpStatusCode.Unauthorized) }
        val client = ZenmoneyApiClient(HttpClient(engine), fixedClock)

        // Do
        val actual = assertFailsWith<ZenmoneyFetchError> { client.fetchFullDiff(syntheticToken) }

        // Check
        assertEquals(ZenmoneyFetchError.Unauthorized::class, actual::class)
    }

    @Test
    fun `WHEN server answers 500 EXPECT Server with that code`() = runTest {
        // Prepare
        val engine = MockEngine { respondError(HttpStatusCode.InternalServerError) }
        val client = ZenmoneyApiClient(HttpClient(engine), fixedClock)

        // Do
        val actual = assertFailsWith<ZenmoneyFetchError.Server> { client.fetchFullDiff(syntheticToken) }

        // Check
        val expected = 500
        assertEquals(expected, actual.code)
    }

    @Test
    fun `WHEN response is broken json EXPECT InvalidResponse`() = runTest {
        // Prepare
        val engine = MockEngine { respond("{not json", HttpStatusCode.OK, jsonHeaders) }
        val client = ZenmoneyApiClient(HttpClient(engine), fixedClock)

        // Do
        val actual = assertFailsWith<ZenmoneyFetchError> { client.fetchFullDiff(syntheticToken) }

        // Check
        assertEquals(ZenmoneyFetchError.InvalidResponse::class, actual::class)
    }

    @Test
    fun `WHEN connection fails EXPECT Network`() = runTest {
        // Prepare
        val engine = MockEngine { throw IllegalStateException("connection lost") }
        val client = ZenmoneyApiClient(HttpClient(engine), fixedClock)

        // Do
        val actual = assertFailsWith<ZenmoneyFetchError> { client.fetchFullDiff(syntheticToken) }

        // Check
        assertEquals(ZenmoneyFetchError.Network::class, actual::class)
    }

    @Test
    fun `WHEN amounts come as int and float EXPECT literals kept`() = runTest {
        // Prepare
        val body = """{"serverTimestamp":1,"account":[{"id":"a","title":"t","type":"cash","startBalance":100,"balance":12.5}]}"""
        val engine = MockEngine { respond(body, HttpStatusCode.OK, jsonHeaders) }
        val client = ZenmoneyApiClient(HttpClient(engine), fixedClock)

        // Do
        val diff = client.fetchFullDiff(syntheticToken)

        // Check
        val expected = listOf(ZenAmount("100"), ZenAmount("12.5"))
        val actual = diff.account.single().let { listOf(it.startBalance, it.balance) }
        assertEquals(expected, actual)
    }
}
