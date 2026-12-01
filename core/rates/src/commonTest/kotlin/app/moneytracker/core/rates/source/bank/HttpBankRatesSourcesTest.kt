package app.moneytracker.core.rates.source.bank

import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.rates.source.RatesSourceException
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private const val ACBA_URL = "https://acba.test/api/pages/currency-rates"
private const val ARDSHIN_URL = "https://ardshin.test/api/currency"
private const val RATE_AM_URL = "https://rate.test/en/armenian-dram-exchange-rates/banks"
private const val EMPTY_ACBA = """{"message":"success","data":[]}"""
private const val EMPTY_ARDSHIN = """{"data":{"currencies":{"cash":[],"no_cash":[]}}}"""

class HttpBankRatesSourcesTest {

    @Test
    fun `WHEN ACBA and Ardshinbank rates fetched EXPECT GET of their endpoints`() = runTest {
        // Prepare
        val requested = mutableListOf<String>()
        val engine = MockEngine { request ->
            requested += "${request.method.value} ${request.url}"
            respond(if (request.url.host == "acba.test") EMPTY_ACBA else EMPTY_ARDSHIN)
        }
        val client = HttpClient(engine)
        val expected = listOf("GET $ACBA_URL", "GET $ARDSHIN_URL")

        // Do
        AcbaRatesSource(client, ACBA_URL).fetch(setOf(Bank.ACBA))
        ArdshinbankRatesSource(client, ARDSHIN_URL).fetch(setOf(Bank.ARDSHINBANK))
        val actual = requested

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN bank of another source requested EXPECT no request`() = runTest {
        // Prepare
        var requests = 0
        val engine = MockEngine {
            requests++
            respond(EMPTY_ACBA)
        }
        val expected = 0

        // Do
        AcbaRatesSource(HttpClient(engine), ACBA_URL).fetch(setOf(Bank.INECOBANK))
        val actual = requests

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate_am answers HTTP error EXPECT source exception with status`() = runTest {
        // Prepare
        val engine = MockEngine { respond("Bad Gateway", HttpStatusCode.BadGateway) }
        val source = RateAmRatesSource(HttpClient(engine), RATE_AM_URL)
        val expected = "rate.am HTTP 502"

        // Do
        val actual = assertFailsWith<RatesSourceException> { source.fetch(setOf(Bank.INECOBANK)) }.message

        // Check
        assertEquals(expected, actual)
    }
}
