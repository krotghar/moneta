package app.moneytracker.core.rates.source.market

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.rates.source.FetchedRate
import app.moneytracker.core.rates.source.MarketRatesSource
import app.moneytracker.core.rates.source.RatesSourceException
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlin.coroutines.cancellation.CancellationException

/** fawazahmed0 currency-api (CC0): jsDelivr first, Cloudflare Pages mirror second. */
internal class FawazRatesSource(
    private val client: HttpClient,
    private val mirrors: List<String> = MIRRORS,
) : MarketRatesSource {

    override suspend fun latest(currency: CurrencyCode): FetchedRate {
        var lastError: Exception? = null
        for (mirror in mirrors) {
            try {
                val response = client.get("$mirror/currencies/${currency.value.lowercase()}.min.json")
                if (!response.status.isSuccess()) throw RatesSourceException("Market HTTP ${response.status.value}")
                return FawazParser.parse(response.bodyAsText(), currency)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw RatesSourceException("Market rate for ${currency.value} unavailable", lastError)
    }

    companion object {
        val MIRRORS = listOf(
            "https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@latest/v1",
            "https://latest.currency-api.pages.dev/v1",
        )
    }
}
