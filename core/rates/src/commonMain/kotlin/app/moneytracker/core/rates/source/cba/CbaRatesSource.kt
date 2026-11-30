package app.moneytracker.core.rates.source.cba

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.rates.source.FetchedRate
import app.moneytracker.core.rates.source.OfficialRatesSource
import app.moneytracker.core.rates.source.OfficialSnapshot
import app.moneytracker.core.rates.source.RatesSourceException
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import io.ktor.http.withCharset
import io.ktor.utils.io.charsets.Charsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

/** SOAP 1.1 client of the Central Bank of Armenia public exchange rates service. */
internal class CbaRatesSource(
    private val client: HttpClient,
    private val endpoint: String = ENDPOINT,
) : OfficialRatesSource {

    override suspend fun latest(): OfficialSnapshot =
        call("ExchangeRatesLatest", "<ExchangeRatesLatest xmlns=\"$NAMESPACE\"/>").let { xml ->
            withContext(Dispatchers.Default) { CbaSoapParser.parseLatest(xml) }
        }

    override suspend fun range(currencies: Set<CurrencyCode>, from: LocalDate, to: LocalDate): List<FetchedRate> {
        if (currencies.isEmpty() || from > to) return emptyList()
        val codes = currencies.map { it.value }.sorted().joinToString(",")
        val body = "<ExchangeRatesByDateRangeByISO xmlns=\"$NAMESPACE\">" +
            "<ISOCodes>$codes</ISOCodes>" +
            "<DateFrom>${from}T00:00:00</DateFrom>" +
            "<DateTo>${to}T00:00:00</DateTo>" +
            "</ExchangeRatesByDateRangeByISO>"
        val xml = call("ExchangeRatesByDateRangeByISO", body)
        return withContext(Dispatchers.Default) { CbaSoapParser.parseRange(xml) }
    }

    private suspend fun call(action: String, body: String): String {
        val envelope = "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<soap:Envelope xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\">" +
            "<soap:Body>$body</soap:Body></soap:Envelope>"
        val response = client.post(endpoint) {
            header("SOAPAction", "\"$NAMESPACE$action\"")
            setBody(TextContent(envelope, ContentType.Text.Xml.withCharset(Charsets.UTF_8)))
        }
        val text = response.bodyAsText()
        // SOAP faults arrive with HTTP 500, the parser reports them with the server's reason.
        if (!response.status.isSuccess() && !text.contains("Fault")) {
            throw RatesSourceException("CBA HTTP ${response.status.value}")
        }
        return text
    }

    companion object {
        const val ENDPOINT = "https://api.cba.am/exchangerates.asmx"
        private const val NAMESPACE = "http://www.cba.am/"
    }
}
