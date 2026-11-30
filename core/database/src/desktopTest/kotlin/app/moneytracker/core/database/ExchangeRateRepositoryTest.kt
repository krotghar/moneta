package app.moneytracker.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.internal.RecordWriter
import app.moneytracker.core.database.repository.SqlExchangeRateRepository
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.ExchangeRateId
import app.moneytracker.core.model.rate.ExchangeRateInput
import app.moneytracker.core.model.rate.RateSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val NOW = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))
private val USD = CurrencyCode("USD")
private val AMD = CurrencyCode("AMD")

private val rateUuid1 = Uuid.parse("00000000-0000-0000-0000-000000000091")
private val rateUuid2 = Uuid.parse("00000000-0000-0000-0000-000000000092")

private val nov10 = LocalDate(2026, 11, 10)
private val nov20 = LocalDate(2026, 11, 20)

private val cbaRate = ExchangeRateInput(nov10, USD, AMD, FixedDecimal.parse("403.25"), RateSource.CBA)
private val manualRate = cbaRate.copy(rate = FixedDecimal.parse("404.5"), source = RateSource.MANUAL)
private val laterRate = ExchangeRateInput(nov20, USD, AMD, FixedDecimal.parse("405"), RateSource.CBA)

class ExchangeRateRepositoryTest {
    private val ids = ArrayDeque(listOf(rateUuid1, rateUuid2))
    private val driver = JdbcSqliteDriver(
        JdbcSqliteDriver.IN_MEMORY,
        Properties().apply { put("foreign_keys", "true") },
        MoneyTrackerDatabase.Schema,
    )
    private val database = MoneyTrackerDatabase(driver)
    private val dispatcher = StandardTestDispatcher()
    private val clock = object : Clock {
        override fun now() = NOW
    }
    private val writer = RecordWriter(database, clock, { authorId }, dispatcher)
    private val repository = SqlExchangeRateRepository(database, writer, { ids.removeFirst() }, dispatcher)

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @Test
    fun `WHEN rate upserted for same date and pair EXPECT rate and source replaced under same id`() =
        runTest(dispatcher) {
            // Prepare
            val expected = listOf(
                ExchangeRate(
                    id = ExchangeRateId(rateUuid1),
                    date = nov10,
                    base = USD,
                    quote = AMD,
                    rate = FixedDecimal.parse("404.5"),
                    source = RateSource.MANUAL,
                    meta = RecordMeta(NOW, NOW, null, authorId),
                ),
            )

            // Do
            repository.upsert(cbaRate)
            repository.upsert(manualRate)
            val actual = repository.observeRates(USD, AMD, nov10, nov20).first()

            // Check
            assertEquals(expected, actual)
        }

    @Test
    fun `WHEN rate observed on or before date EXPECT nearest earlier rate`() = runTest(dispatcher) {
        // Prepare
        val expected = ExchangeRateId(rateUuid1)
        repository.upsert(cbaRate)
        repository.upsert(laterRate)

        // Do
        val actual = repository.observeRateOnOrBefore(USD, AMD, LocalDate(2026, 11, 15)).first()?.id

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no rate exists on or before date EXPECT null`() = runTest(dispatcher) {
        // Prepare
        repository.upsert(laterRate)

        // Do
        val actual = repository.observeRateOnOrBefore(USD, AMD, nov10).first()

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN rates upserted in batch with repeated key EXPECT one row per key and ids in input order`() =
        runTest(dispatcher) {
            // Prepare
            val expected = listOf(ExchangeRateId(rateUuid1), ExchangeRateId(rateUuid2), ExchangeRateId(rateUuid1)) to
                listOf(FixedDecimal.parse("404.5"), FixedDecimal.parse("405"))

            // Do
            val ids = repository.upsertAll(listOf(cbaRate, laterRate, manualRate))
            val actual = ids to repository.observeRates(USD, AMD, nov10, nov20).first().map { it.rate }

            // Check
            assertEquals(expected, actual)
        }
}
