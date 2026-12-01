package app.moneytracker.feature.currency.calculator

import app.moneytracker.core.designsystem.component.CalcKey
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.ExchangeRateId
import app.moneytracker.core.model.rate.ExchangeRateInput
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.model.repository.ExchangeRateRepository
import app.moneytracker.core.rates.TrackedCurrencies
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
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
private val GEL = CurrencyCode("GEL")
private val KZT = CurrencyCode("KZT")
private val fri = LocalDate(2030, 5, 17)
private val mon = LocalDate(2030, 5, 20)
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)
private val monNoon = object : Clock {
    override fun now(): Instant = Instant.parse("2030-05-20T08:00:00Z")
}

private fun rate(id: Long, date: LocalDate, currency: CurrencyCode, value: String, source: RateSource) =
    ExchangeRate(ExchangeRateId(Uuid.fromLongs(0, id)), date, currency, AMD, FixedDecimal.parse(value), source, meta)

private val eurFri = rate(1, fri, EUR, "422", RateSource.CBA)
private val usdMon = rate(2, mon, USD, "387.5", RateSource.CBA)
private val gelMon = rate(3, mon, GEL, "145", RateSource.MARKET)
private val allRates = listOf(eurFri, usdMon, gelMon)

private class ListRepository(private val rates: List<ExchangeRate>) : ExchangeRateRepository {
    override fun observeRates(base: CurrencyCode, quote: CurrencyCode, from: LocalDate, to: LocalDate): Flow<List<ExchangeRate>> =
        flowOf(rates.filter { it.base == base && it.date in from..to }.sortedBy { it.date })

    override fun observeRateOnOrBefore(base: CurrencyCode, quote: CurrencyCode, date: LocalDate): Flow<ExchangeRate?> =
        flowOf(rates.filter { it.base == base && it.date <= date }.maxByOrNull { it.date })

    override suspend fun upsert(input: ExchangeRateInput): ExchangeRateId = error("not used")
    override suspend fun upsertAll(inputs: List<ExchangeRateInput>): List<ExchangeRateId> = error("not used")
    override suspend fun delete(id: ExchangeRateId) = error("not used")
}

private class PendingRepository : ExchangeRateRepository {
    override fun observeRates(base: CurrencyCode, quote: CurrencyCode, from: LocalDate, to: LocalDate): Flow<List<ExchangeRate>> = emptyFlow()
    override fun observeRateOnOrBefore(base: CurrencyCode, quote: CurrencyCode, date: LocalDate): Flow<ExchangeRate?> = emptyFlow()
    override suspend fun upsert(input: ExchangeRateInput): ExchangeRateId = error("not used")
    override suspend fun upsertAll(inputs: List<ExchangeRateInput>): List<ExchangeRateId> = error("not used")
    override suspend fun delete(id: ExchangeRateId) = error("not used")
}

private class StubTracked(currencies: Set<CurrencyCode>) : TrackedCurrencies {
    val flow = MutableStateFlow(currencies)
    override fun observe(): Flow<Set<CurrencyCode>> = flow.map { it }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CurrencyCalculatorViewModelTest {

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.viewModel(tracked: Set<CurrencyCode>, rates: List<ExchangeRate> = allRates): CurrencyCalculatorViewModel {
        val viewModel = CurrencyCalculatorViewModel(StubTracked(tracked), ListRepository(rates), monNoon)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        return viewModel
    }

    @Test
    fun `WHEN opened EXPECT drams first then the rest by code without the source`() = runTest {
        // Prepare
        val viewModel = viewModel(setOf(USD, EUR, GEL))
        val expected = listOf(AMD, GEL, USD)

        // Do
        val actual = viewModel.state.value.rows.map { it.currency }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN opened EXPECT the first tracked currency with a rate as the source`() = runTest {
        // Prepare
        val viewModel = viewModel(setOf(KZT, USD, EUR))
        val expected = EUR

        // Do
        val actual = viewModel.state.value.source

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no tracked currency has a rate EXPECT drams as the source`() = runTest {
        // Prepare
        val viewModel = viewModel(setOf(KZT))
        val expected = AMD

        // Do
        val actual = viewModel.state.value.source

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a market rate is used EXPECT the market note in the row`() = runTest {
        // Prepare
        val viewModel = viewModel(setOf(USD, GEL))
        viewModel.selectSource(USD)
        val expected = "1\u00A0$ = 2,67\u00A0GEL · рыночный"

        // Do
        val actual = viewModel.state.value.rows.first { it.currency == GEL }.sub

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currency has no rate EXPECT a disabled row without amount`() = runTest {
        // Prepare
        val viewModel = viewModel(setOf(USD, KZT))
        val expected = CalcRow(KZT, "курса ещё нет", null, enabled = false)

        // Do
        val actual = viewModel.state.value.rows.first { it.currency == KZT }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expression typed and another source chosen EXPECT the expression kept`() = runTest {
        // Prepare
        val viewModel = viewModel(setOf(USD, EUR))
        listOf(CalcKey.Digit(1), CalcKey.Digit(0), CalcKey.Digit(0), CalcKey.Times, CalcKey.Digit(3)).forEach(viewModel::onKey)
        val expected = Triple(USD, "300", "100 × 3 =")

        // Do
        viewModel.selectSource(USD)
        val state = viewModel.state.value
        val actual = Triple(state.source, state.valueText, state.expressionText)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another source chosen EXPECT rows recounted without it and with the old source`() = runTest {
        // Prepare
        val viewModel = viewModel(setOf(USD, EUR))
        viewModel.onKey(CalcKey.Digit(1))
        viewModel.onKey(CalcKey.Digit(0))
        viewModel.onKey(CalcKey.Digit(0))
        val expected = listOf(
            CalcRow(AMD, "1\u00A0$ = 387,50\u00A0֏", "38\u2009\u2060750\u00A0֏", enabled = true),
            CalcRow(EUR, "1\u00A0$ = 0,9182\u00A0€", "91,82\u00A0€", enabled = true),
        )

        // Do
        viewModel.selectSource(USD)
        val actual = viewModel.state.value.rows

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN dividing by zero EXPECT dashes in all rows`() = runTest {
        // Prepare
        val viewModel = viewModel(setOf(USD, EUR))
        listOf(CalcKey.Digit(5), CalcKey.Divide, CalcKey.Digit(0)).forEach(viewModel::onKey)
        val expected = listOf<String?>(null, null)

        // Do
        val actual = viewModel.state.value.rows.map { it.amount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rates have different dates EXPECT the latest one`() = runTest {
        // Prepare
        val viewModel = viewModel(setOf(USD, EUR))
        val expected = mon

        // Do
        val actual = viewModel.state.value.rateDate

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rates have not arrived EXPECT loading state`() = runTest {
        // Prepare
        val viewModel = CurrencyCalculatorViewModel(StubTracked(setOf(USD)), PendingRepository(), monNoon)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        val expected = true

        // Do
        val actual = viewModel.state.value.loading

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a currency with an earlier code is tracked later EXPECT the pinned source stays`() = runTest {
        // Prepare
        val tracked = StubTracked(setOf(USD))
        val viewModel = CurrencyCalculatorViewModel(tracked, ListRepository(allRates), monNoon)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        val expected = USD

        // Do
        tracked.flow.value = setOf(USD, EUR)
        val actual = viewModel.state.value.source

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no currency is tracked EXPECT loaded state with drams`() = runTest {
        // Prepare
        val viewModel = viewModel(emptySet())
        val expected = Pair(false, AMD)

        // Do
        val actual = viewModel.state.value.let { it.loading to it.source }

        // Check
        assertEquals(expected, actual)
    }
}
