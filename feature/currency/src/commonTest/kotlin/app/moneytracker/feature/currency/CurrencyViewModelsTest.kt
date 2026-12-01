package app.moneytracker.feature.currency

import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.ExchangeRateId
import app.moneytracker.core.model.rate.ExchangeRateInput
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.model.repository.ExchangeRateRepository
import app.moneytracker.core.rates.FailedRange
import app.moneytracker.core.rates.HistoryResult
import app.moneytracker.core.rates.ManualRates
import app.moneytracker.core.rates.RatesRefresher
import app.moneytracker.core.rates.RefreshResult
import app.moneytracker.core.rates.TrackedCurrencies
import app.moneytracker.feature.currency.history.CurrencyHistoryState
import app.moneytracker.feature.currency.history.CurrencyHistoryViewModel
import app.moneytracker.feature.currency.history.HistoryNotice
import app.moneytracker.feature.currency.history.ManualRateError
import app.moneytracker.feature.currency.rates.CurrencyRateRow
import app.moneytracker.feature.currency.rates.CurrencyRatesState
import app.moneytracker.feature.currency.rates.CurrencyRatesViewModel
import app.moneytracker.feature.currency.rates.RefreshStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val EUR = CurrencyCode("EUR")
private val fri = LocalDate(2030, 5, 17)
private val mon = LocalDate(2030, 5, 20)
private val tue = LocalDate(2030, 5, 21)
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)
private val monNoon = object : Clock {
    override fun now(): Instant = Instant.parse("2030-05-20T08:00:00Z")
}

private val usdFri = ExchangeRate(ExchangeRateId(Uuid.fromLongs(0, 1)), fri, USD, AMD, FixedDecimal.parse("400"), RateSource.CBA, meta)
private val usdMon = ExchangeRate(ExchangeRateId(Uuid.fromLongs(0, 2)), mon, USD, AMD, FixedDecimal.parse("401"), RateSource.MARKET, meta)
private val usdTue = ExchangeRate(ExchangeRateId(Uuid.fromLongs(0, 3)), tue, USD, AMD, FixedDecimal.parse("402"), RateSource.MANUAL, meta)
private val refreshCrash = IllegalStateException("database closed")
private val updated = RefreshResult.Updated(mon, setOf(USD), emptySet(), emptySet(), null)

private class ListRepository(private val rates: List<ExchangeRate>) : ExchangeRateRepository {
    override fun observeRates(base: CurrencyCode, quote: CurrencyCode, from: LocalDate, to: LocalDate): Flow<List<ExchangeRate>> =
        flowOf(rates.filter { it.base == base && it.date in from..to }.sortedBy { it.date })

    override fun observeRateOnOrBefore(base: CurrencyCode, quote: CurrencyCode, date: LocalDate): Flow<ExchangeRate?> =
        flowOf(rates.filter { it.base == base && it.date <= date }.maxByOrNull { it.date })

    override suspend fun upsert(input: ExchangeRateInput): ExchangeRateId = error("not used")
    override suspend fun upsertAll(inputs: List<ExchangeRateInput>): List<ExchangeRateId> = error("not used")
    override suspend fun delete(id: ExchangeRateId) = error("not used")
}

private class StubTracked(currencies: Set<CurrencyCode>) : TrackedCurrencies {
    val flow = MutableStateFlow(currencies)
    override fun observe(): Flow<Set<CurrencyCode>> = flow.map { it }
}

private class CountingRefresher : RatesRefresher {
    var refreshes = 0
    override suspend fun refresh(): RefreshResult {
        refreshes++
        return updated
    }

    override suspend fun refreshIfStale(): RefreshResult = error("not used")
}

private val saveCrash = IllegalStateException("disk full")
private val offline = HistoryResult(0, emptySet(), listOf(FailedRange(mon, mon, IllegalStateException("offline"))), null)

private class RecordingManualRates(
    private val failSet: Boolean = false,
    private val clearResult: HistoryResult? = null,
) : ManualRates {
    val sets = mutableListOf<Triple<CurrencyCode, LocalDate, FixedDecimal>>()
    override suspend fun set(currency: CurrencyCode, date: LocalDate, perUnit: FixedDecimal): ExchangeRateId {
        if (failSet) throw saveCrash
        sets += Triple(currency, date, perUnit)
        return ExchangeRateId(Uuid.fromLongs(0, 9))
    }

    override suspend fun clear(currency: CurrencyCode, date: LocalDate): HistoryResult? = clearResult
}

@OptIn(ExperimentalCoroutinesApi::class)
class CurrencyViewModelsTest {

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `WHEN rates screen observed EXPECT tracked currencies sorted with latest rate up to today`() = runTest {
        // Prepare
        val viewModel = CurrencyRatesViewModel(
            StubTracked(setOf(USD, EUR)), ListRepository(listOf(usdFri, usdMon, usdTue)), CountingRefresher(), monNoon,
        )
        val expected = CurrencyRatesState(listOf(CurrencyRateRow(EUR, null), CurrencyRateRow(USD, usdMon)), RefreshStatus.Idle, mon)

        // Do
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        val actual = viewModel.state.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN refresh requested EXPECT refresher called once and result in state`() = runTest {
        // Prepare
        val refresher = CountingRefresher()
        val viewModel = CurrencyRatesViewModel(StubTracked(emptySet()), ListRepository(emptyList()), refresher, monNoon)
        val expected = CurrencyRatesState(emptyList(), RefreshStatus.Finished(updated), mon)

        // Do
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        viewModel.refresh()
        val actual = viewModel.state.value

        // Check
        assertEquals(expected, actual)
        val expectedCalls = 1
        val actualCalls = refresher.refreshes
        assertEquals(expectedCalls, actualCalls)
    }

    @Test
    fun `WHEN manual rate typed with comma and thousands space EXPECT parsed rate saved and no error`() = runTest {
        // Prepare
        val manualRates = RecordingManualRates()
        val viewModel = CurrencyHistoryViewModel(USD, ListRepository(listOf(usdFri, usdMon)), manualRates, monNoon)
        val expected = null to CurrencyHistoryState(USD, mon, listOf(usdMon, usdFri), null)

        // Do
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        val returned = viewModel.setManualRate(mon, " 1 401,25 ")
        val actual = returned to viewModel.state.value

        // Check
        assertEquals(expected, actual)
        val expectedCalls = listOf(Triple(USD, mon, FixedDecimal.parse("1401.25")))
        val actualCalls = manualRates.sets
        assertEquals(expectedCalls, actualCalls)
    }

    @Test
    fun `WHEN manual rate typed with thin space and word joiner between thousands EXPECT parsed rate saved`() = runTest {
        // Prepare
        val manualRates = RecordingManualRates()
        val viewModel = CurrencyHistoryViewModel(USD, ListRepository(listOf(usdFri, usdMon)), manualRates, monNoon)
        val expected = listOf(Triple(USD, mon, FixedDecimal.parse("1401.25")))

        // Do
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        viewModel.setManualRate(mon, "1\u2009\u2060401,25")
        val actual = manualRates.sets

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN manual rate is invalid EXPECT validation error returned and nothing saved`() = runTest {
        // Prepare
        val manualRates = RecordingManualRates()
        val viewModel = CurrencyHistoryViewModel(USD, ListRepository(emptyList()), manualRates, monNoon)
        val expected = mapOf(
            "abc" to ManualRateError.NOT_A_NUMBER,
            "0" to ManualRateError.NOT_POSITIVE,
            "future" to ManualRateError.FUTURE_DATE,
        )

        // Do
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        val actual = mapOf(
            "abc" to viewModel.setManualRate(mon, "abc"),
            "0" to viewModel.setManualRate(mon, "0"),
            "future" to viewModel.setManualRate(tue, "400"),
        )

        // Check
        assertEquals(expected, actual)
        val expectedCalls = emptyList<Triple<CurrencyCode, LocalDate, FixedDecimal>>()
        val actualCalls = manualRates.sets
        assertEquals(expectedCalls, actualCalls)
    }

    @Test
    fun `WHEN refresh throws EXPECT failed result in state instead of endless progress`() = runTest {
        // Prepare
        val refresher = object : RatesRefresher {
            override suspend fun refresh(): RefreshResult = throw refreshCrash
            override suspend fun refreshIfStale(): RefreshResult = error("not used")
        }
        val viewModel = CurrencyRatesViewModel(StubTracked(emptySet()), ListRepository(emptyList()), refresher, monNoon)
        val expected = RefreshStatus.Finished(RefreshResult.Failed(refreshCrash))

        // Do
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        viewModel.refresh()
        val actual = viewModel.state.value.refresh

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saving manual rate throws EXPECT save failed notice`() = runTest {
        // Prepare
        val viewModel = CurrencyHistoryViewModel(USD, ListRepository(emptyList()), RecordingManualRates(failSet = true), monNoon)
        val expected = HistoryNotice.SAVE_FAILED

        // Do
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        viewModel.setManualRate(mon, "400")
        val actual = viewModel.state.value.notice

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN manual rate cleared but official day failed to load EXPECT official not loaded notice`() = runTest {
        // Prepare
        val viewModel = CurrencyHistoryViewModel(USD, ListRepository(emptyList()), RecordingManualRates(clearResult = offline), monNoon)
        val expected = HistoryNotice.OFFICIAL_NOT_LOADED

        // Do
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        viewModel.clearManualRate(mon)
        val actual = viewModel.state.value.notice

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN notice dismissed EXPECT notice cleared`() = runTest {
        // Prepare
        val viewModel = CurrencyHistoryViewModel(USD, ListRepository(emptyList()), RecordingManualRates(failSet = true), monNoon)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        viewModel.setManualRate(mon, "400")
        val expected: HistoryNotice? = null

        // Do
        viewModel.dismissNotice()
        val actual = viewModel.state.value.notice

        // Check
        assertEquals(expected, actual)
    }
}
