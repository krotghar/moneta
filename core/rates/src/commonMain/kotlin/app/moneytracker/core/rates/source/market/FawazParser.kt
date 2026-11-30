package app.moneytracker.core.rates.source.market

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.rates.source.FetchedRate
import app.moneytracker.core.rates.source.RatesSourceException
import app.moneytracker.core.rates.source.parseRate
import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Reads `currencies/<code>.json` of fawazahmed0 currency-api: `{"date":…,"<code>":{"amd":…}}`. */
internal object FawazParser {

    fun parse(json: String, currency: CurrencyCode): FetchedRate {
        val root = try {
            Json.parseToJsonElement(json) as? JsonObject
        } catch (e: SerializationException) {
            throw RatesSourceException("Malformed market response", e)
        } ?: throw RatesSourceException("Malformed market response")
        val dateText = (root["date"] as? JsonPrimitive)?.content
            ?: throw RatesSourceException("Missing date in market response")
        val date = try {
            LocalDate.parse(dateText)
        } catch (e: IllegalArgumentException) {
            throw RatesSourceException("Malformed date '$dateText'", e)
        }
        val rates = root[currency.value.lowercase()] as? JsonObject
            ?: throw RatesSourceException("Missing ${currency.value} in market response")
        // The literal is read as text so that no Double rounding gets into the rate.
        val amd = (rates["amd"] as? JsonPrimitive)?.takeUnless { it.isString }?.content
            ?: throw RatesSourceException("Missing AMD rate for ${currency.value}")
        return FetchedRate(currency, date, parseRate(amd))
    }
}
