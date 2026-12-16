package app.moneta.core.rates.net

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.request.get
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** As the browser engine fails: neither an [Exception] nor an [Error]. */
private class EngineFailure : Throwable("Failed to fetch")

class NetworkErrorsTest {

    @Test
    fun `WHEN engine fails with a throwable that is not an exception EXPECT IOException with the cause`() = runTest {
        // Prepare
        val client = HttpClient(MockEngine { throw EngineFailure() }) { install(NetworkErrors) }
        val expected = EngineFailure::class

        // Do
        val actual = assertFailsWith<IOException> { client.get("https://rates.test/") }.cause?.let { it::class }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN engine fails with an exception EXPECT it passes unchanged`() = runTest {
        // Prepare
        val client = HttpClient(MockEngine { throw IllegalStateException("boom") }) { install(NetworkErrors) }
        val expected = "boom"

        // Do
        val actual = assertFailsWith<IllegalStateException> { client.get("https://rates.test/") }.message

        // Check
        assertEquals(expected, actual)
    }
}
