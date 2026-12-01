package app.moneytracker.core.rates.source.bank

import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.rates.source.RatesSourceException
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private suspend fun HttpClient.getText(url: String, name: String): String {
    val response = get(url)
    if (!response.status.isSuccess()) throw RatesSourceException("$name HTTP ${response.status.value}")
    return response.bodyAsText()
}

/** The internal JSON API of the Ardshinbank site: cash and non-cash rates, no card rate. */
internal class ArdshinbankRatesSource(
    private val client: HttpClient,
    private val url: String = URL,
) : BankRatesSource {
    override val banks: Set<Bank> = setOf(Bank.ARDSHINBANK)

    override suspend fun fetch(banks: Set<Bank>): List<FetchedBankRate> {
        if (Bank.ARDSHINBANK !in banks) return emptyList()
        val json = client.getText(url, "Ardshinbank")
        return withContext(Dispatchers.Default) { ArdshinbankParser.parse(json) }
    }

    companion object {
        const val URL = "https://ardshinbank.am/api/currency"
    }
}

/** The internal JSON API of the ACBA site: non-cash, card and cash rates. */
internal class AcbaRatesSource(
    private val client: HttpClient,
    private val url: String = URL,
) : BankRatesSource {
    override val banks: Set<Bank> = setOf(Bank.ACBA)

    override suspend fun fetch(banks: Set<Bank>): List<FetchedBankRate> {
        if (Bank.ACBA !in banks) return emptyList()
        val json = client.getText(url, "ACBA")
        return withContext(Dispatchers.Default) { AcbaParser.parse(json) }
    }

    companion object {
        const val URL = "https://acba.am/api/pages/currency-rates"
    }
}

/** rate.am, the aggregator of every bank; its terms allow using the data only with a reference to rate.am. */
internal class RateAmRatesSource(
    private val client: HttpClient,
    private val url: String = URL,
) : BankRatesSource {
    override val banks: Set<Bank> = Bank.entries.toSet()

    override suspend fun fetch(banks: Set<Bank>): List<FetchedBankRate> {
        if (banks.isEmpty()) return emptyList()
        val html = client.getText(url, "rate.am")
        return withContext(Dispatchers.Default) { RateAmParser.parse(html, banks) }
    }

    companion object {
        const val URL = "https://www.rate.am/en/armenian-dram-exchange-rates/banks"
    }
}
