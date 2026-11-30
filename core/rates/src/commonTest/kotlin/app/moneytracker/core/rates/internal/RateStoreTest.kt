package app.moneytracker.core.rates.internal

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.ExchangeRateId
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.rates.fake.FAKE_META
import app.moneytracker.core.rates.fake.FakeExchangeRateRepository
import app.moneytracker.core.rates.source.FetchedRate
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val USD = CurrencyCode("USD")
private val AMD = CurrencyCode("AMD")
private val fri = LocalDate(2030, 5, 17)
private val sat = LocalDate(2030, 5, 18)
private val mon = LocalDate(2030, 5, 20)
private val tue = LocalDate(2030, 5, 21)


private val marketFri = ExchangeRate(ExchangeRateId(Uuid.fromLongs(0, 1)), fri, USD, AMD, FixedDecimal.parse("402"), RateSource.MARKET, FAKE_META)
private val marketSat = ExchangeRate(ExchangeRateId(Uuid.fromLongs(0, 2)), sat, USD, AMD, FixedDecimal.parse("402.5"), RateSource.MARKET, FAKE_META)
private val manualMon = ExchangeRate(ExchangeRateId(Uuid.fromLongs(0, 3)), mon, USD, AMD, FixedDecimal.parse("399"), RateSource.MANUAL, FAKE_META)
private val marketTue = ExchangeRate(ExchangeRateId(Uuid.fromLongs(0, 4)), tue, USD, AMD, FixedDecimal.parse("403"), RateSource.MARKET, FAKE_META)

class RateStoreTest {

    @Test
    fun `WHEN official range applied over market rows EXPECT same-day replaced weekend removed manual and later market kept`() =
        runTest {
            // Prepare
            val repository = FakeExchangeRateRepository(listOf(marketFri, marketSat, manualMon, marketTue))
            val store = RateStore(repository)
            val official = listOf(
                FetchedRate(USD, fri, FixedDecimal.parse("400")),
                FetchedRate(USD, mon, FixedDecimal.parse("401")),
            )
            val expected = listOf(
                marketFri.copy(rate = FixedDecimal.parse("400"), source = RateSource.CBA),
                manualMon,
                marketTue,
            )

            // Do
            store.applyOfficial(official, fri, tue)
            val actual = repository.rates.value.sortedBy { it.date }

            // Check
            assertEquals(expected, actual)
        }

    @Test
    fun `WHEN official row dated outside requested window EXPECT row ignored and manual rate kept`() = runTest {
        // Prepare
        val repository = FakeExchangeRateRepository(listOf(manualMon))
        val store = RateStore(repository)
        val expected = listOf(manualMon)

        // Do
        store.applyOfficial(listOf(FetchedRate(USD, mon, FixedDecimal.parse("401"))), tue, tue)
        val actual = repository.rates.value

        // Check
        assertEquals(expected, actual)
    }
}
