package app.moneytracker.core.rates.internal

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.ExchangeRateId
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.rates.HistoryProgress
import app.moneytracker.core.rates.HistoryResult
import app.moneytracker.core.rates.RatesHistoryLoader
import app.moneytracker.core.rates.fake.FAKE_META
import app.moneytracker.core.rates.fake.FakeExchangeRateRepository
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val USD = CurrencyCode("USD")
private val AMD = CurrencyCode("AMD")
private val mon = LocalDate(2030, 5, 20)
private val reloaded = HistoryResult(1, emptySet(), emptyList(), null)

private class RecordingHistory : RatesHistoryLoader {
    val calls = mutableListOf<Triple<Set<CurrencyCode>, LocalDate, LocalDate>>()

    override suspend fun load(
        currencies: Set<CurrencyCode>,
        from: LocalDate,
        to: LocalDate,
        onProgress: (HistoryProgress) -> Unit,
    ): HistoryResult {
        calls += Triple(currencies, from, to)
        return reloaded
    }
}

class DefaultManualRatesTest {

    @Test
    fun `WHEN manual rate set over official one EXPECT manual source stored`() = runTest {
        // Prepare
        val official = ExchangeRate(
            ExchangeRateId(Uuid.fromLongs(0, 1)), mon, USD, AMD, FixedDecimal.parse("400"), RateSource.CBA, FAKE_META,
        )
        val repository = FakeExchangeRateRepository(listOf(official))
        val manualRates = DefaultManualRates(RateStore(repository), RecordingHistory())
        val expected = listOf(official.copy(rate = FixedDecimal.parse("405.5"), source = RateSource.MANUAL))

        // Do
        manualRates.set(USD, mon, FixedDecimal.parse("405.5"))
        val actual = repository.rates.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN manual rate cleared EXPECT row deleted and official day reloaded`() = runTest {
        // Prepare
        val manual = ExchangeRate(
            ExchangeRateId(Uuid.fromLongs(0, 1)), mon, USD, AMD, FixedDecimal.parse("405"), RateSource.MANUAL, FAKE_META,
        )
        val repository = FakeExchangeRateRepository(listOf(manual))
        val history = RecordingHistory()
        val manualRates = DefaultManualRates(RateStore(repository), history)
        val expected = reloaded to emptyList<ExchangeRate>()
        val expectedCalls = listOf(Triple(setOf(USD), mon, mon))

        // Do
        val result = manualRates.clear(USD, mon)
        val actual = result to repository.rates.value
        val actualCalls = history.calls

        // Check
        assertEquals(expected, actual)
        assertEquals(expectedCalls, actualCalls)
    }

    @Test
    fun `WHEN clearing a date without manual rate EXPECT nothing deleted and nothing reloaded`() = runTest {
        // Prepare
        val official = ExchangeRate(
            ExchangeRateId(Uuid.fromLongs(0, 1)), mon, USD, AMD, FixedDecimal.parse("400"), RateSource.CBA, FAKE_META,
        )
        val repository = FakeExchangeRateRepository(listOf(official))
        val history = RecordingHistory()
        val manualRates = DefaultManualRates(RateStore(repository), history)
        val expected = null to listOf(official)
        val expectedCalls = emptyList<Triple<Set<CurrencyCode>, LocalDate, LocalDate>>()

        // Do
        val result = manualRates.clear(USD, mon)
        val actual = result to repository.rates.value
        val actualCalls = history.calls

        // Check
        assertEquals(expected, actual)
        assertEquals(expectedCalls, actualCalls)
    }
}
