package app.moneytracker.core.rates.source.cba

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.rates.source.FetchedRate
import app.moneytracker.core.rates.source.OfficialSnapshot
import app.moneytracker.core.rates.source.RatesSourceException
import app.moneytracker.core.rates.source.parseRate
import kotlinx.datetime.LocalDate

/**
 * Hand-written reader for the two CBA response shapes: `ExchangeRates` (latest) and the
 * `ExchangeRatesByRange` DataSet rows. The responses are flat and machine-generated, so a full
 * XML library is not needed.
 */
internal object CbaSoapParser {

    fun parseLatest(xml: String): OfficialSnapshot {
        checkFault(xml)
        val date = parseDate(requireText(xml, "CurrentDate"))
        val rates = readRows(elements(xml, "ExchangeRate")) { row -> row.toRate(date) }
        return OfficialSnapshot(date, rates)
    }

    fun parseRange(xml: String): List<FetchedRate> {
        checkFault(xml)
        if (!xml.contains("ExchangeRatesByDateRangeByISOResult")) {
            throw RatesSourceException("Unexpected CBA range response")
        }
        return readRows(elements(xml, "ExchangeRatesByRange")) { row ->
            row.toRate(parseDate(requireText(row, "RateDate")))
        }
    }

    /**
     * A single odd row (a nil rate, an unknown code) is skipped so it does not send every other
     * currency to the market fallback; a response where no row is readable is a format error.
     */
    private fun readRows(rows: List<String>, read: (String) -> FetchedRate): List<FetchedRate> {
        var firstError: RatesSourceException? = null
        val parsed = rows.mapNotNull { row ->
            try {
                read(row)
            } catch (e: RatesSourceException) {
                if (firstError == null) firstError = e
                null
            }
        }
        if (parsed.isEmpty()) firstError?.let { throw it }
        return parsed
    }

    private fun String.toRate(date: LocalDate): FetchedRate {
        val iso = requireText(this, "ISO")
        val currency = try {
            CurrencyCode(iso)
        } catch (e: IllegalArgumentException) {
            throw RatesSourceException("Malformed currency code '$iso'", e)
        }
        val nominal = requireText(this, "Amount").toIntOrNull()
            ?: throw RatesSourceException("Malformed nominal for $iso")
        return FetchedRate(currency, date, parseRate(requireText(this, "Rate"), nominal))
    }

    /** `2022-01-03T00:00:00+04:00` and `2026-11-27T00:00:00` are both Yerevan dates. */
    private fun parseDate(text: String): LocalDate = try {
        LocalDate.parse(text.take(10))
    } catch (e: IllegalArgumentException) {
        throw RatesSourceException("Malformed date '$text'", e)
    }

    private fun checkFault(xml: String) {
        if (elementPattern("Fault").containsMatchIn(xml)) {
            val reason = elements(xml, "faultstring").firstOrNull()?.let(::unescape) ?: "unknown"
            throw RatesSourceException("CBA fault: $reason")
        }
    }

    private fun requireText(xml: String, name: String): String =
        elements(xml, name).firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw RatesSourceException("Missing <$name> in CBA response")

    private fun elements(xml: String, name: String): List<String> =
        elementPattern(name).findAll(xml).map { it.groupValues[1] }.toList()

    private val patterns: Map<String, Regex> = listOf(
        "CurrentDate", "ExchangeRate", "ExchangeRatesByRange", "ISO", "Amount", "Rate", "RateDate", "Fault",
        "faultstring",
    ).associateWith { name ->
        Regex("<(?:[A-Za-z_][\\w.-]*:)?$name(?:\\s[^>]*)?>([\\s\\S]*?)</(?:[A-Za-z_][\\w.-]*:)?$name>")
    }

    private fun elementPattern(name: String): Regex = patterns.getValue(name)

    private fun unescape(text: String): String = text
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
        .replace("&amp;", "&")
}
