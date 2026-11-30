package app.moneytracker.core.rates.internal

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.ExchangeRateId
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.rates.RefreshResult
import app.moneytracker.core.rates.TrackedCurrencies
import app.moneytracker.core.rates.fake.FAKE_META
import app.moneytracker.core.rates.fake.FakeExchangeRateRepository
import app.moneytracker.core.rates.source.FetchedRate
import app.moneytracker.core.rates.source.MarketRatesSource
import app.moneytracker.core.rates.source.OfficialRatesSource
import app.moneytracker.core.rates.source.OfficialSnapshot
import app.moneytracker.core.rates.source.RatesSourceException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val USD = CurrencyCode("USD")
private val EUR = CurrencyCode("EUR")
private val GEL = CurrencyCode("GEL")
private val AMD = CurrencyCode("AMD")

private val mon = LocalDate(2030, 5, 20)
private val tue = LocalDate(2030, 5, 21)

// 08:00 UTC is 12:00 in Yerevan, the same calendar day.
private val monNoon = Instant.parse("2030-05-20T08:00:00Z")
private val tueNoon = Instant.parse("2030-05-21T08:00:00Z")

private val officialDown = RatesSourceException("CBA HTTP 503")

private class MutableClock(var now: Instant) : Clock {
    override fun now(): Instant = now
}

private class StubOfficial(
    var snapshot: OfficialSnapshot?,
    var rangeRows: List<FetchedRate> = emptyList(),
) : OfficialRatesSource {
    val calls = mutableListOf<String>()

    override suspend fun latest(): OfficialSnapshot {
        calls += "latest"
        return snapshot ?: throw officialDown
    }

    override suspend fun range(currencies: Set<CurrencyCode>, from: LocalDate, to: LocalDate): List<FetchedRate> {
        calls += "range $currencies $from..$to"
        return rangeRows
    }
}

private class StubMarket(private val rates: Map<CurrencyCode, FetchedRate>) : MarketRatesSource {
    val calls = mutableListOf<CurrencyCode>()

    override suspend fun latest(currency: CurrencyCode): FetchedRate {
        calls += currency
        return rates[currency] ?: throw RatesSourceException("Market down")
    }
}

private class StubTracked(private val currencies: Set<CurrencyCode>) : TrackedCurrencies {
    override fun observe(): Flow<Set<CurrencyCode>> = flowOf(currencies)
}

private val officialMon = OfficialSnapshot(
    mon,
    listOf(
        FetchedRate(USD, mon, FixedDecimal.parse("400")),
        FetchedRate(EUR, mon, FixedDecimal.parse("430")),
        FetchedRate(CurrencyCode("JPY"), mon, FixedDecimal.parse("2.6")),
    ),
)
private val marketUsdMon = FetchedRate(USD, mon, FixedDecimal.parse("401.5"))
private val marketGelMon = FetchedRate(GEL, mon, FixedDecimal.parse("145"))

class DefaultRatesRefresherTest {

    @Test
    fun `WHEN bank answers EXPECT official rates stored only for tracked currencies`() = runTest {
        // Prepare
        val repository = FakeExchangeRateRepository()
        val refresher = DefaultRatesRefresher(
            StubOfficial(officialMon), StubMarket(emptyMap()), RateStore(repository), StubTracked(setOf(USD, EUR)),
            MutableClock(monNoon),
        )
        val expected = listOf(
            USD to FixedDecimal.parse("400") to RateSource.CBA,
            EUR to FixedDecimal.parse("430") to RateSource.CBA,
        )

        // Do
        refresher.refresh()
        val actual = repository.rates.value.map { it.base to it.rate to it.source }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN bank is down EXPECT market rates stored with market source and reported`() = runTest {
        // Prepare
        val repository = FakeExchangeRateRepository()
        val refresher = DefaultRatesRefresher(
            StubOfficial(null), StubMarket(mapOf(USD to marketUsdMon)), RateStore(repository), StubTracked(setOf(USD)),
            MutableClock(monNoon),
        )
        val expected = RefreshResult.Updated(
            officialDate = null,
            official = emptySet(),
            market = setOf(USD),
            missing = emptySet(),
            officialError = officialDown,
        ) to listOf(USD to FixedDecimal.parse("401.5") to RateSource.MARKET)

        // Do
        val result = refresher.refresh()
        val actual = result to repository.rates.value.map { it.base to it.rate to it.source }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN bank answers next day after market fallback EXPECT market rate replaced by official one`() = runTest {
        // Prepare
        val repository = FakeExchangeRateRepository()
        val official = StubOfficial(null)
        val clock = MutableClock(monNoon)
        val refresher = DefaultRatesRefresher(
            official, StubMarket(mapOf(USD to marketUsdMon)), RateStore(repository), StubTracked(setOf(USD)), clock,
        )
        refresher.refresh()
        clock.now = tueNoon
        official.snapshot = OfficialSnapshot(tue, listOf(FetchedRate(USD, tue, FixedDecimal.parse("399"))))
        official.rangeRows = listOf(
            FetchedRate(USD, mon, FixedDecimal.parse("400")),
            FetchedRate(USD, tue, FixedDecimal.parse("399")),
        )
        val expected = listOf(
            mon to FixedDecimal.parse("400") to RateSource.CBA,
            tue to FixedDecimal.parse("399") to RateSource.CBA,
        )

        // Do
        refresher.refresh()
        val actual = repository.rates.value.sortedBy { it.date }.map { it.date to it.rate to it.source }

        // Check
        assertEquals(expected, actual)
        val expectedCalls = listOf("latest", "latest", "range [USD] $mon..$tue")
        val actualCalls = official.calls
        assertEquals(expectedCalls, actualCalls)
    }

    @Test
    fun `WHEN user edited market rate before bank answered EXPECT manual rate kept`() = runTest {
        // Prepare
        val manual = ExchangeRate(
            ExchangeRateId(Uuid.fromLongs(0, 1)), mon, USD, AMD, FixedDecimal.parse("405"), RateSource.MANUAL, FAKE_META,
        )
        val repository = FakeExchangeRateRepository(listOf(manual))
        val refresher = DefaultRatesRefresher(
            StubOfficial(officialMon), StubMarket(emptyMap()), RateStore(repository), StubTracked(setOf(USD)),
            MutableClock(monNoon),
        )
        val expected = listOf(manual)

        // Do
        refresher.refresh()
        val actual = repository.rates.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN bank does not quote a tracked currency EXPECT market rate for it only`() = runTest {
        // Prepare
        val repository = FakeExchangeRateRepository()
        val market = StubMarket(mapOf(GEL to marketGelMon))
        val refresher = DefaultRatesRefresher(
            StubOfficial(officialMon), market, RateStore(repository), StubTracked(setOf(USD, GEL)), MutableClock(monNoon),
        )
        val expected = RefreshResult.Updated(
            officialDate = mon,
            official = setOf(USD),
            market = setOf(GEL),
            missing = emptySet(),
            officialError = null,
        )

        // Do
        val actual = refresher.refresh()

        // Check
        assertEquals(expected, actual)
        val expectedCalls = listOf(GEL)
        val actualCalls = market.calls
        assertEquals(expectedCalls, actualCalls)
    }

    @Test
    fun `WHEN both sources fail EXPECT failed result with bank error`() = runTest {
        // Prepare
        val refresher = DefaultRatesRefresher(
            StubOfficial(null), StubMarket(emptyMap()), RateStore(FakeExchangeRateRepository()), StubTracked(setOf(USD)),
            MutableClock(monNoon),
        )
        val expected = RefreshResult.Failed(officialDown)

        // Do
        val actual = refresher.refresh()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN today's official rates already stored EXPECT stale check skips download`() = runTest {
        // Prepare
        val stored = ExchangeRate(
            ExchangeRateId(Uuid.fromLongs(0, 1)), mon, USD, AMD, FixedDecimal.parse("400"), RateSource.CBA, FAKE_META,
        )
        val official = StubOfficial(officialMon)
        val refresher = DefaultRatesRefresher(
            official, StubMarket(emptyMap()), RateStore(FakeExchangeRateRepository(listOf(stored))), StubTracked(setOf(USD)),
            MutableClock(monNoon),
        )
        val expected = RefreshResult.UpToDate

        // Do
        val actual = refresher.refreshIfStale()

        // Check
        assertEquals(expected, actual)
        val expectedCalls = emptyList<String>()
        val actualCalls = official.calls
        assertEquals(expectedCalls, actualCalls)
    }

    @Test
    fun `WHEN only market rate stored for today EXPECT stale check downloads`() = runTest {
        // Prepare
        val stored = ExchangeRate(
            ExchangeRateId(Uuid.fromLongs(0, 1)), mon, USD, AMD, FixedDecimal.parse("401.5"), RateSource.MARKET, FAKE_META,
        )
        val official = StubOfficial(officialMon)
        val refresher = DefaultRatesRefresher(
            official, StubMarket(emptyMap()), RateStore(FakeExchangeRateRepository(listOf(stored))), StubTracked(setOf(USD)),
            MutableClock(monNoon),
        )
        val expected = listOf("latest")

        // Do
        refresher.refreshIfStale()
        val actual = official.calls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN bank answered on Saturday with Friday rates EXPECT next stale check skips download`() = runTest {
        // Prepare
        val sat = LocalDate(2030, 5, 18)
        val fri = LocalDate(2030, 5, 17)
        val official = StubOfficial(OfficialSnapshot(fri, listOf(FetchedRate(USD, fri, FixedDecimal.parse("400")))))
        val refresher = DefaultRatesRefresher(
            official, StubMarket(mapOf(GEL to FetchedRate(GEL, sat, FixedDecimal.parse("145")))),
            RateStore(FakeExchangeRateRepository()), StubTracked(setOf(USD, GEL)),
            MutableClock(Instant.parse("2030-05-18T08:00:00Z")),
        )
        refresher.refreshIfStale()
        val expected = RefreshResult.UpToDate
        val expectedCalls = listOf("latest")

        // Do
        val actual = refresher.refreshIfStale()
        val actualCalls = official.calls

        // Check
        assertEquals(expected, actual)
        assertEquals(expectedCalls, actualCalls)
    }
}
