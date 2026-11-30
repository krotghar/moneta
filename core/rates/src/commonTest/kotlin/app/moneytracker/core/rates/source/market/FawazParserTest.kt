package app.moneytracker.core.rates.source.market

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.rates.source.FetchedRate
import app.moneytracker.core.rates.source.RatesSourceException
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val USD = CurrencyCode("USD")
private val VND = CurrencyCode("VND")

// Synthetic, shaped like `currencies/usd.min.json` from the 0.2 spike.
private const val USD_JSON = """{"date":"2030-05-17","usd":{"aed":3.6725,"amd":401.12345678904999999999,"eur":0.9}}"""
private const val VND_JSON = """{"date":"2030-05-17","vnd":{"amd":1.5E-2,"usd":3.9e-5}}"""
private const val NO_AMD_JSON = """{"date":"2030-05-17","usd":{"eur":0.9}}"""

class FawazParserTest {

    @Test
    fun `WHEN market file parsed EXPECT AMD per unit kept without double rounding`() {
        // Prepare
        val expected = FetchedRate(USD, LocalDate(2030, 5, 17), FixedDecimal.parse("401.123456789"))

        // Do
        val actual = FawazParser.parse(USD_JSON, USD)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate is in exponent notation EXPECT plain decimal`() {
        // Prepare
        val expected = FetchedRate(VND, LocalDate(2030, 5, 17), FixedDecimal.parse("0.015"))

        // Do
        val actual = FawazParser.parse(VND_JSON, VND)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN AMD missing in market file EXPECT source exception`() {
        // Prepare
        val expected = "Missing AMD rate for USD"

        // Do
        val actual = assertFailsWith<RatesSourceException> { FawazParser.parse(NO_AMD_JSON, USD) }.message

        // Check
        assertEquals(expected, actual)
    }
}
