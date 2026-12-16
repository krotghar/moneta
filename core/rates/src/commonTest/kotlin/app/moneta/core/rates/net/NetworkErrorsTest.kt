package app.moneta.core.rates.net

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.request.get
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** The JS error inside the browser engine's failure. */
private class JsFailure : Throwable("TypeError: Failed to fetch")

private val webRule: (Throwable) -> Boolean = { false }

class NetworkErrorsTest {

    @Test
    fun `WHEN browser engine fails with Fail to fetch EXPECT IOException`() = runTest {
        // Prepare
        val client = HttpClient(MockEngine { throw Error("Fail to fetch", JsFailure()) }) { install(networkErrors(webRule)) }
        val expected = "Fail to fetch"

        // Do
        val actual = assertFailsWith<IOException> { client.get("https://rates.test/") }.cause?.message

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN engine fails with a bare throwable on the web EXPECT IOException`() = runTest {
        // Prepare
        val client = HttpClient(MockEngine { throw JsFailure() }) { install(networkErrors(webRule)) }
        val expected = "TypeError: Failed to fetch"

        // Do
        val actual = assertFailsWith<IOException> { client.get("https://rates.test/") }.cause?.message

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN engine fails with an Error on the JVM EXPECT it passes unchanged`() = runTest {
        // Prepare
        val client = HttpClient(MockEngine { throw Error("fatal") }) { install(NetworkErrors) }
        val expected = "fatal"

        // Do
        val actual = assertFailsWith<Error> { client.get("https://rates.test/") }.message

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN engine fails with an exception EXPECT it passes unchanged`() = runTest {
        // Prepare
        val client = HttpClient(MockEngine { throw IllegalStateException("boom") }) { install(networkErrors(webRule)) }
        val expected = "boom"

        // Do
        val actual = assertFailsWith<IllegalStateException> { client.get("https://rates.test/") }.message

        // Check
        assertEquals(expected, actual)
    }
}
