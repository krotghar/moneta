package app.moneytracker.core.rates.source.bank

import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.rate.BankRateType
import app.moneytracker.core.rates.source.RatesSourceException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Reads `ardshinbank.am/api/currency`: `data.currencies.cash[]` and `no_cash[]` of `{type, buy, sell}`. */
internal object ArdshinbankParser {

    fun parse(json: String): List<FetchedBankRate> {
        val currencies = try {
            ((Json.parseToJsonElement(json) as? JsonObject)?.get("data") as? JsonObject)?.get("currencies") as? JsonObject
        } catch (e: SerializationException) {
            throw RatesSourceException("Malformed Ardshinbank response", e)
        } ?: throw RatesSourceException("No currencies in Ardshinbank response")
        val groups = mapOf("cash" to BankRateType.CASH, "no_cash" to BankRateType.NONCASH)
        if (groups.keys.none { currencies[it] is JsonArray }) throw RatesSourceException("No rate lists in Ardshinbank response")
        return groups.flatMap { (key, type) ->
            (currencies[key] as? JsonArray).orEmpty().mapNotNull { element ->
                val row = element as? JsonObject ?: return@mapNotNull null
                val currency = bankCurrencyOrNull(row.text("type")) ?: return@mapNotNull null
                val buy = bankRateOrNull(row.text("buy"))
                val sell = bankRateOrNull(row.text("sell"))
                if (buy == null && sell == null) null else FetchedBankRate(Bank.ARDSHINBANK, type, currency, buy, sell)
            }
        }
    }
}

internal fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.content
