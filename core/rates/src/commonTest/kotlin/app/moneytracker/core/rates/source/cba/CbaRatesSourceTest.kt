package app.moneytracker.core.rates.source.cba

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.rates.source.RatesSourceException
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private const val ENDPOINT = "https://cba.test/exchangerates.asmx"
private const val EMPTY_RANGE_XML = """<soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"><soap:Body><ExchangeRatesByDateRangeByISOResponse xmlns="http://www.cba.am/"><ExchangeRatesByDateRangeByISOResult /></ExchangeRatesByDateRangeByISOResponse></soap:Body></soap:Envelope>"""

private const val FAULT_XML = """<soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"><soap:Body><soap:Fault><faultcode>soap:Server</faultcode><faultstring>Bad date</faultstring></soap:Fault></soap:Body></soap:Envelope>"""

private data class SentRequest(val url: String, val soapAction: String?, val body: String)

class CbaRatesSourceTest {

    @Test
    fun `WHEN range requested EXPECT SOAP action and sorted ISO codes with date bounds`() = runTest {
        // Prepare
        val sent = mutableListOf<SentRequest>()
        val engine = MockEngine { request ->
            sent += SentRequest(request.url.toString(), request.headers["SOAPAction"], request.body.toByteArray().decodeToString())
            respond(EMPTY_RANGE_XML)
        }
        val source = CbaRatesSource(HttpClient(engine), ENDPOINT)
        val expected = listOf(
            SentRequest(
                ENDPOINT,
                "\"http://www.cba.am/ExchangeRatesByDateRangeByISO\"",
                "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
                    "<soap:Envelope xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\"><soap:Body>" +
                    "<ExchangeRatesByDateRangeByISO xmlns=\"http://www.cba.am/\"><ISOCodes>EUR,USD</ISOCodes>" +
                    "<DateFrom>2020-01-01T00:00:00</DateFrom><DateTo>2020-12-31T00:00:00</DateTo>" +
                    "</ExchangeRatesByDateRangeByISO></soap:Body></soap:Envelope>",
            ),
        )

        // Do
        source.range(setOf(CurrencyCode("USD"), CurrencyCode("EUR")), LocalDate(2020, 1, 1), LocalDate(2020, 12, 31))
        val actual = sent

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server answers HTTP error without SOAP fault EXPECT source exception with status`() = runTest {
        // Prepare
        val engine = MockEngine { respond("Service Unavailable", HttpStatusCode.ServiceUnavailable) }
        val source = CbaRatesSource(HttpClient(engine), ENDPOINT)
        val expected = "CBA HTTP 503"

        // Do
        val actual = assertFailsWith<RatesSourceException> { source.latest() }.message

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server answers HTTP 500 with SOAP fault EXPECT server reason in exception`() = runTest {
        // Prepare
        val engine = MockEngine { respond(FAULT_XML, HttpStatusCode.InternalServerError) }
        val source = CbaRatesSource(HttpClient(engine), ENDPOINT)
        val expected = "CBA fault: Bad date"

        // Do
        val actual = assertFailsWith<RatesSourceException> { source.latest() }.message

        // Check
        assertEquals(expected, actual)
    }
}
