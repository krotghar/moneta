package app.moneytracker.core.rates.internal

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.rates.FailedRange
import app.moneytracker.core.rates.HistoryProgress
import app.moneytracker.core.rates.HistoryResult
import app.moneytracker.core.rates.fake.FakeExchangeRateRepository
import app.moneytracker.core.rates.source.FetchedRate
import app.moneytracker.core.rates.source.OfficialRatesSource
import app.moneytracker.core.rates.source.OfficialSnapshot
import app.moneytracker.core.rates.source.RatesSourceException
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant

private val USD = CurrencyCode("USD")
private val XAU = CurrencyCode("XAU")
private val yearDown = RatesSourceException("CBA HTTP 500")

private val fixedClock = object : Clock {
    override fun now(): Instant = Instant.parse("2001-06-15T08:00:00Z")
}

/** Answers USD on the first day of each requested range; fails for the year 2000. */
private class RangeRecorder : OfficialRatesSource {
    val ranges = mutableListOf<Pair<LocalDate, LocalDate>>()

    override suspend fun latest(): OfficialSnapshot = error("not used")

    override suspend fun range(currencies: Set<CurrencyCode>, from: LocalDate, to: LocalDate): List<FetchedRate> {
        ranges += from to to
        if (from.year == 2000) throw yearDown
        return listOf(FetchedRate(USD, from, FixedDecimal.parse("550")))
    }
}

class DefaultRatesHistoryLoaderTest {

    @Test
    fun `WHEN history spans years before archive start EXPECT yearly ranges clamped to archive and today`() = runTest {
        // Prepare
        val source = RangeRecorder()
        val loader = DefaultRatesHistoryLoader(source, RateStore(FakeExchangeRateRepository()), fixedClock)
        val expected = listOf(
            LocalDate(2000, 1, 11) to LocalDate(2000, 12, 31),
            LocalDate(2001, 1, 1) to LocalDate(2001, 6, 15),
        )

        // Do
        loader.load(setOf(USD), LocalDate(1999, 3, 1), LocalDate(2002, 1, 1))
        val actual = source.ranges

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one year fails EXPECT other years written and failed range and silent currency reported`() = runTest {
        // Prepare
        val progress = mutableListOf<HistoryProgress>()
        val loader = DefaultRatesHistoryLoader(RangeRecorder(), RateStore(FakeExchangeRateRepository()), fixedClock)
        val expected = HistoryResult(
            written = 1,
            withoutRates = setOf(XAU),
            failed = listOf(FailedRange(LocalDate(2000, 1, 11), LocalDate(2000, 12, 31), yearDown)),
            notCoveredBefore = LocalDate(2000, 1, 11),
        ) to listOf(HistoryProgress(1, 2), HistoryProgress(2, 2))

        // Do
        val result = loader.load(setOf(USD, XAU), LocalDate(1999, 3, 1), LocalDate(2001, 12, 31)) { progress += it }
        val actual = result to progress

        // Check
        assertEquals(expected, actual)
    }
}
