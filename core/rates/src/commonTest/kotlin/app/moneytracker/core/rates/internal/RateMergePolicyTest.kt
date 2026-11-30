package app.moneytracker.core.rates.internal

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.ExchangeRateId
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.rates.fake.FAKE_META
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val rate400 = FixedDecimal.parse("400")
private val rate401 = FixedDecimal.parse("401")
private val stored = ExchangeRate(
    ExchangeRateId(Uuid.fromLongs(0, 1)), LocalDate(2030, 5, 17), CurrencyCode("USD"), CurrencyCode("AMD"), rate400,
    RateSource.CBA, FAKE_META,
)

class RateMergePolicyTest {

    @Test
    fun `WHEN each source meets each stored source EXPECT manual kept official over market identical skipped`() {
        // Prepare
        val expected = mapOf(
            "nothing <- CBA" to true,
            "CBA <- CBA same" to false,
            "CBA <- CBA changed" to true,
            "CBA <- MARKET" to false,
            "MARKET <- CBA same value" to true,
            "MARKET <- MARKET changed" to true,
            "MARKET <- MARKET same" to false,
            "MANUAL <- CBA" to false,
            "MANUAL <- MARKET" to false,
            "MANUAL <- MANUAL same" to true,
            "CBA <- MANUAL" to true,
        )

        // Do
        val actual = mapOf(
            "nothing <- CBA" to RateMergePolicy.shouldWrite(null, rate400, RateSource.CBA),
            "CBA <- CBA same" to RateMergePolicy.shouldWrite(stored, rate400, RateSource.CBA),
            "CBA <- CBA changed" to RateMergePolicy.shouldWrite(stored, rate401, RateSource.CBA),
            "CBA <- MARKET" to RateMergePolicy.shouldWrite(stored, rate401, RateSource.MARKET),
            "MARKET <- CBA same value" to RateMergePolicy.shouldWrite(stored.copy(source = RateSource.MARKET), rate400, RateSource.CBA),
            "MARKET <- MARKET changed" to RateMergePolicy.shouldWrite(stored.copy(source = RateSource.MARKET), rate401, RateSource.MARKET),
            "MARKET <- MARKET same" to RateMergePolicy.shouldWrite(stored.copy(source = RateSource.MARKET), rate400, RateSource.MARKET),
            "MANUAL <- CBA" to RateMergePolicy.shouldWrite(stored.copy(source = RateSource.MANUAL), rate401, RateSource.CBA),
            "MANUAL <- MARKET" to RateMergePolicy.shouldWrite(stored.copy(source = RateSource.MANUAL), rate401, RateSource.MARKET),
            "MANUAL <- MANUAL same" to RateMergePolicy.shouldWrite(stored.copy(source = RateSource.MANUAL), rate400, RateSource.MANUAL),
            "CBA <- MANUAL" to RateMergePolicy.shouldWrite(stored, rate400, RateSource.MANUAL),
        )

        // Check
        assertEquals(expected, actual)
    }
}
