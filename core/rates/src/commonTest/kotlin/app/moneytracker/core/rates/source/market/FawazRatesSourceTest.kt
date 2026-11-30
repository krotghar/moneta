package app.moneytracker.core.rates.source.market

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.rates.source.FetchedRate
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private val GEL = CurrencyCode("GEL")
private const val PRIMARY = "https://primary.test/v1"
private const val MIRROR = "https://mirror.test/v1"
private const val GEL_JSON = """{"date":"2030-05-17","gel":{"amd":145.5}}"""

class FawazRatesSourceTest {

    @Test
    fun `WHEN primary mirror fails EXPECT rate from second mirror after one request to each`() = runTest {
        // Prepare
        val requested = mutableListOf<String>()
        val engine = MockEngine { request ->
            requested += request.url.toString()
            if (request.url.host == "primary.test") respond("", HttpStatusCode.NotFound) else respond(GEL_JSON)
        }
        val source = FawazRatesSource(HttpClient(engine), listOf(PRIMARY, MIRROR))
        val expected = FetchedRate(GEL, LocalDate(2030, 5, 17), FixedDecimal.parse("145.5"))

        // Do
        val actual = source.latest(GEL)

        // Check
        assertEquals(expected, actual)
        val expectedCalls = listOf("$PRIMARY/currencies/gel.min.json", "$MIRROR/currencies/gel.min.json")
        val actualCalls = requested
        assertEquals(expectedCalls, actualCalls)
    }
}
