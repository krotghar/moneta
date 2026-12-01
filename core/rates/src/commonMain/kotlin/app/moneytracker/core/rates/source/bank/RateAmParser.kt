package app.moneytracker.core.rates.source.bank

import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.rate.BankRateType
import app.moneytracker.core.rates.source.RatesSourceException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reads the banks page of rate.am. The data is not in a public API but in the Next.js RSC payload of the page:
 * `self.__next_f.push([1,"<chunk>"])` scripts whose chunks, joined, are rows `<hex id>:<json>`. A value `"$<id>"`
 * refers to another row. The bank map is `{"<slug>": {lastUpdated, rates: {USD: {CASH, CLEARING, CARD: {buy, sell}}}}}`;
 * `CLEARING` is the non-cash rate, keys with `/` are cross rates.
 */
internal object RateAmParser {
    private val rowPattern = Regex("""^([0-9a-f]+):([\[{].*)$""")
    private val refPattern = Regex("""^\$([0-9a-f]+)$""")
    private val types = mapOf("CASH" to BankRateType.CASH, "CLEARING" to BankRateType.NONCASH, "CARD" to BankRateType.CARD)
    private const val MAX_DEPTH = 8
    private const val PUSH_PREFIX = "self.__next_f.push([1,\""

    fun parse(html: String, banks: Set<Bank>): List<FetchedBankRate> {
        val rows = rows(payload(html))
        val bySlug = Bank.entries.associateBy { it.rateAmSlug }
        // The page has other maps keyed by bank slugs too (bank cards); the rates map is the one whose banks have rates.
        val bankMap = rows.values.firstNotNullOfOrNull { row ->
            (row as? JsonObject)?.takeIf { map ->
                map.count { (slug, value) -> slug in bySlug && (resolve(value, rows) as? JsonObject)?.containsKey("rates") == true } >=
                    MIN_KNOWN_BANKS
            }
        } ?: throw RatesSourceException("No bank rates on rate.am page")
        return bankMap.flatMap { (slug, value) ->
            val bank = bySlug[slug]?.takeIf { it in banks } ?: return@flatMap emptyList()
            val rates = (resolve(value, rows) as? JsonObject)?.let { resolve(it["rates"], rows) } as? JsonObject
                ?: return@flatMap emptyList()
            rates.flatMap { (code, byType) ->
                val currency = bankCurrencyOrNull(code) ?: return@flatMap emptyList()
                val typed = resolve(byType, rows) as? JsonObject ?: return@flatMap emptyList()
                typed.mapNotNull { (typeKey, sides) ->
                    val type = types[typeKey] ?: return@mapNotNull null
                    val pair = resolve(sides, rows) as? JsonObject ?: return@mapNotNull null
                    val buy = bankRateOrNull((pair["buy"] as? JsonPrimitive)?.content)
                    val sell = bankRateOrNull((pair["sell"] as? JsonPrimitive)?.content)
                    if (buy == null && sell == null) null else FetchedBankRate(bank, type, currency, buy, sell)
                }
            }
        }
    }

    private fun payload(html: String): String {
        val chunks = stringLiterals(html).map { literal ->
            try {
                (Json.parseToJsonElement(literal) as JsonPrimitive).content
            } catch (e: SerializationException) {
                throw RatesSourceException("Malformed rate.am page chunk", e)
            }
        }
        if (chunks.isEmpty()) throw RatesSourceException("No data chunks on rate.am page")
        return chunks.joinToString("")
    }

    /**
     * The JSON string literals of `self.__next_f.push([1,"…"])`, quotes included. Scanned by hand: a regular
     * expression over a chunk of tens of kilobytes overflows the stack of `java.util.regex`.
     */
    private fun stringLiterals(html: String): List<String> {
        val literals = mutableListOf<String>()
        var from = 0
        while (true) {
            val start = html.indexOf(PUSH_PREFIX, from)
            if (start < 0) return literals
            val open = start + PUSH_PREFIX.length - 1
            var index = open + 1
            while (index < html.length && html[index] != '"') index += if (html[index] == '\\') 2 else 1
            if (index >= html.length) throw RatesSourceException("Unterminated rate.am page chunk")
            literals += html.substring(open, index + 1)
            from = index + 1
        }
    }

    private fun rows(payload: String): Map<String, JsonElement> = payload.lineSequence().mapNotNull { line ->
        val match = rowPattern.matchEntire(line) ?: return@mapNotNull null
        val element = try {
            Json.parseToJsonElement(match.groupValues[2])
        } catch (_: SerializationException) {
            return@mapNotNull null
        }
        match.groupValues[1] to element
    }.toMap()

    private fun resolve(element: JsonElement?, rows: Map<String, JsonElement>, depth: Int = 0): JsonElement? {
        if (depth > MAX_DEPTH || element !is JsonPrimitive || !element.isString) return element
        val id = refPattern.matchEntire(element.content)?.groupValues?.get(1) ?: return element
        return resolve(rows[id], rows, depth + 1)
    }

    private const val MIN_KNOWN_BANKS = 3
}
