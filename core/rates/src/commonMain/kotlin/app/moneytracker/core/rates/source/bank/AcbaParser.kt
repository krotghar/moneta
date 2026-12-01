package app.moneytracker.core.rates.source.bank

import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.rate.BankRateType
import app.moneytracker.core.rates.source.RatesSourceException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * Reads `acba.am/api/pages/currency-rates`: `data[]` of `{currency, buy, sell, buycardsrate, sellcardsrate,
 * buycashrate, sellcashrate, …}`; `buy`/`sell` are the non-cash rates.
 */
internal object AcbaParser {
    private val columns = listOf(
        Triple(BankRateType.NONCASH, "buy", "sell"),
        Triple(BankRateType.CARD, "buycardsrate", "sellcardsrate"),
        Triple(BankRateType.CASH, "buycashrate", "sellcashrate"),
    )

    fun parse(json: String): List<FetchedBankRate> {
        val rows = try {
            (Json.parseToJsonElement(json) as? JsonObject)?.get("data") as? JsonArray
        } catch (e: SerializationException) {
            throw RatesSourceException("Malformed ACBA response", e)
        } ?: throw RatesSourceException("No rates in ACBA response")
        return rows.flatMap { element ->
            val row = element as? JsonObject ?: return@flatMap emptyList()
            val currency = bankCurrencyOrNull(row.text("currency")) ?: return@flatMap emptyList()
            columns.mapNotNull { (type, buyKey, sellKey) ->
                val buy = bankRateOrNull(row.text(buyKey))
                val sell = bankRateOrNull(row.text(sellKey))
                if (buy == null && sell == null) null else FetchedBankRate(Bank.ACBA, type, currency, buy, sell)
            }
        }
    }
}
