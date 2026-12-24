package app.moneta.core.rates.internal

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.rate.ExchangeRate
import app.moneta.core.model.rate.ExchangeRateId
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.rate.RateSource
import app.moneta.core.rates.RatesCalendar.AMD
import app.moneta.core.rates.ServerOfficialRate
import app.moneta.core.rates.fake.FAKE_META
import app.moneta.core.rates.fake.FakeBankRateRepository
import app.moneta.core.rates.fake.FakeExchangeRateRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val USD = CurrencyCode("USD")
private val EUR = CurrencyCode("EUR")
private val dec1 = LocalDate(2026, 12, 1)
private val year = (0 until 365).map { LocalDate(2025, 1, 1).plus(it, DateTimeUnit.DAY) }
private val manualDay = LocalDate(2025, 3, 3)
private val sameDay = LocalDate(2025, 4, 4)
private val marketDay = LocalDate(2025, 5, 5)
private val yearOfRates = year.map { ServerOfficialRate(it, USD, FixedDecimal.parse("390"), market = false) }

/** Remembers every write call with its rows. */
private class WriteLog(private val stored: FakeExchangeRateRepository) : ExchangeRateRepository by stored {
    val batches = mutableListOf<List<ExchangeRateInput>>()
    val dates get() = batches.flatten().map { it.date }

    override suspend fun upsert(input: ExchangeRateInput): ExchangeRateId {
        batches += listOf(input)
        return stored.upsert(input)
    }

    override suspend fun upsertAll(inputs: List<ExchangeRateInput>): List<ExchangeRateId> {
        batches += inputs
        return stored.upsertAll(inputs)
    }
}

private fun dailyRates(count: Int) =
    (0 until count).map { ServerOfficialRate(LocalDate(2020, 1, 1).plus(it, DateTimeUnit.DAY), USD, FixedDecimal.parse("390"), market = false) }

class DefaultServerRatesWriterTest {

    private fun stored(source: RateSource, currency: CurrencyCode, rate: String) =
        ExchangeRate(ExchangeRateId(Uuid.random()), dec1, currency, AMD, FixedDecimal.parse(rate), source, FAKE_META)

    @Test
    fun `WHEN server sends official rates EXPECT manual kept and market replaced`() = runTest {
        // Prepare
        val repository = FakeExchangeRateRepository(listOf(stored(RateSource.MANUAL, USD, "400"), stored(RateSource.MARKET, EUR, "420")))
        val writer = DefaultServerRatesWriter(RateStore(repository), FakeBankRateRepository())
        val expected = setOf(Triple(USD, FixedDecimal.parse("400"), RateSource.MANUAL), Triple(EUR, FixedDecimal.parse("425"), RateSource.CBA))

        // Do
        writer.writeOfficial(
            listOf(
                ServerOfficialRate(dec1, USD, FixedDecimal.parse("390"), market = false),
                ServerOfficialRate(dec1, EUR, FixedDecimal.parse("425"), market = false),
            ),
        )
        val actual = repository.rates.value.map { Triple(it.base, it.rate, it.source) }.toSet()

        // Check
        assertEquals(expected, actual)
    }

    private fun yearRepository() = FakeExchangeRateRepository(
        listOf(
            stored(RateSource.MANUAL, USD, "400").copy(date = manualDay),
            stored(RateSource.CBA, USD, "390").copy(date = sameDay),
            stored(RateSource.MARKET, USD, "395").copy(date = marketDay),
        ),
    )

    @Test
    fun `WHEN server sends a year of official rates EXPECT manual and unchanged rows not written`() = runTest {
        // Prepare
        val log = WriteLog(yearRepository())
        val writer = DefaultServerRatesWriter(RateStore(log), FakeBankRateRepository())

        // Do
        writer.writeOfficial(yearOfRates)
        val actual = log.dates

        // Check
        val expected = year - manualDay - sameDay
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server sends the same year again EXPECT nothing written`() = runTest {
        // Prepare
        val log = WriteLog(yearRepository())
        val writer = DefaultServerRatesWriter(RateStore(log), FakeBankRateRepository())
        writer.writeOfficial(yearOfRates)
        log.batches.clear()

        // Do
        writer.writeOfficial(yearOfRates)
        val actual = log.dates

        // Check
        val expected = emptyList<LocalDate>()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server sends market rate over official EXPECT official kept`() = runTest {
        // Prepare
        val repository = FakeExchangeRateRepository(listOf(stored(RateSource.CBA, USD, "390")))
        val writer = DefaultServerRatesWriter(RateStore(repository), FakeBankRateRepository())
        val expected = listOf(RateSource.CBA to FixedDecimal.parse("390"))

        // Do
        writer.writeOfficial(listOf(ServerOfficialRate(dec1, USD, FixedDecimal.parse("391"), market = true)))
        val actual = repository.rates.value.map { it.source to it.rate }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one key comes as market and official rate EXPECT the official one written once`() = runTest {
        // Prepare
        val log = WriteLog(FakeExchangeRateRepository())
        val writer = DefaultServerRatesWriter(RateStore(log), FakeBankRateRepository())

        // Do
        writer.writeOfficial(
            listOf(
                ServerOfficialRate(dec1, USD, FixedDecimal.parse("395"), market = true),
                ServerOfficialRate(dec1, USD, FixedDecimal.parse("391"), market = false),
            ),
        )
        val actual = log.batches

        // Check
        val expected = listOf(listOf(ExchangeRateInput(dec1, USD, AMD, FixedDecimal.parse("391"), RateSource.CBA)))
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one key comes twice with different official rates EXPECT the last one written once`() = runTest {
        // Prepare
        val log = WriteLog(FakeExchangeRateRepository())
        val writer = DefaultServerRatesWriter(RateStore(log), FakeBankRateRepository())

        // Do
        writer.writeOfficial(
            listOf(
                ServerOfficialRate(dec1, USD, FixedDecimal.parse("391"), market = false),
                ServerOfficialRate(dec1, USD, FixedDecimal.parse("392"), market = false),
            ),
        )
        val actual = log.batches

        // Check
        val expected = listOf(listOf(ExchangeRateInput(dec1, USD, AMD, FixedDecimal.parse("392"), RateSource.CBA)))
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the manual rate was deleted EXPECT the server rate written`() = runTest {
        // Prepare
        val repository = FakeExchangeRateRepository(listOf(stored(RateSource.MANUAL, USD, "400")))
        val store = RateStore(repository)
        store.deleteManual(USD, dec1)
        val writer = DefaultServerRatesWriter(store, FakeBankRateRepository())

        // Do
        writer.writeOfficial(listOf(ServerOfficialRate(dec1, USD, FixedDecimal.parse("390"), market = false)))
        val actual = repository.rates.value.map { it.source to it.rate }

        // Check
        val expected = listOf(RateSource.CBA to FixedDecimal.parse("390"))
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server sends one row over the batch size EXPECT two writes`() = runTest {
        // Prepare
        val log = WriteLog(FakeExchangeRateRepository())
        val writer = DefaultServerRatesWriter(RateStore(log), FakeBankRateRepository())

        // Do
        writer.writeOfficial(dailyRates(501))
        val actual = log.batches.map { it.size }

        // Check
        val expected = listOf(500, 1)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one key comes as official in the first batch and market in the second EXPECT the official one kept`() = runTest {
        // Prepare
        val repository = FakeExchangeRateRepository()
        val writer = DefaultServerRatesWriter(RateStore(repository), FakeBankRateRepository())
        val first = dailyRates(1).single()

        // Do
        writer.writeOfficial(dailyRates(500) + first.copy(perUnit = FixedDecimal.parse("395"), market = true))
        val actual = repository.rates.value.single { it.date == first.date }.let { it.source to it.rate }

        // Check
        val expected = RateSource.CBA to FixedDecimal.parse("390")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a date of the second batch has a manual rate EXPECT it kept`() = runTest {
        // Prepare
        val manualDate = dailyRates(501).last().date
        val repository = FakeExchangeRateRepository(listOf(stored(RateSource.MANUAL, USD, "400").copy(date = manualDate)))
        val writer = DefaultServerRatesWriter(RateStore(repository), FakeBankRateRepository())

        // Do
        writer.writeOfficial(dailyRates(501))
        val actual = repository.rates.value.single { it.date == manualDate }.let { it.source to it.rate }

        // Check
        val expected = RateSource.MANUAL to FixedDecimal.parse("400")
        assertEquals(expected, actual)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `WHEN server sends 1200 rows EXPECT an observer notified once per batch`() = runTest {
        // Prepare
        val repository = FakeExchangeRateRepository()
        val writer = DefaultServerRatesWriter(RateStore(repository), FakeBankRateRepository())
        val sizes = mutableListOf<Int>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            repository.observeRates(USD, AMD, LocalDate(2020, 1, 1), dec1).collect { sizes += it.size }
        }

        // Do
        writer.writeOfficial(dailyRates(1200))
        val actual = sizes

        // Check
        val expected = listOf(0, 500, 1000, 1200)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server sends no rates EXPECT nothing written`() = runTest {
        // Prepare
        val log = WriteLog(FakeExchangeRateRepository())
        val writer = DefaultServerRatesWriter(RateStore(log), FakeBankRateRepository())

        // Do
        writer.writeOfficial(emptyList())
        val actual = log.batches

        // Check
        val expected = emptyList<List<ExchangeRateInput>>()
        assertEquals(expected, actual)
    }
}

class DefaultServerRatesWriterBankTest {
    private fun row(currency: String, buy: String) = app.moneta.core.model.rate.BankRate(
        dec1, app.moneta.core.model.rate.Bank.ACBA, app.moneta.core.model.rate.BankRateType.CASH, CurrencyCode(currency),
        FixedDecimal.parse(buy), null, kotlin.time.Instant.fromEpochMilliseconds(1),
    )

    @Test
    fun `WHEN server sends one changed currency of a bank day EXPECT other currencies of that day kept`() = runTest {
        // Prepare
        val bankRates = FakeBankRateRepository(listOf(row("USD", "390"), row("EUR", "420")))
        val writer = DefaultServerRatesWriter(RateStore(FakeExchangeRateRepository()), bankRates)
        val expected = setOf("USD" to FixedDecimal.parse("391"), "EUR" to FixedDecimal.parse("420"))

        // Do
        writer.writeBank(listOf(row("USD", "391")))
        val actual = bankRates.snapshot(app.moneta.core.model.rate.Bank.ACBA, dec1).map { it.currency.value to it.buy }.toSet()

        // Check
        assertEquals(expected, actual)
    }
}
