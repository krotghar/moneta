package app.moneytracker.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.internal.RecordWriter
import app.moneytracker.core.database.repository.SqlSettingsRepository
import app.moneytracker.core.model.budget.BudgetSettings
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.money.CurrencyCode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.YearMonth
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val NOW = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val otherAuthorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000bbbb"))
private val authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))

class SettingsRepositoryTest {
    private var currentAuthor = authorId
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
    private val writer = RecordWriter(database, clock, { currentAuthor }, dispatcher)
    private val repository = SqlSettingsRepository(database, writer, dispatcher)

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @Test
    fun `WHEN nothing set EXPECT empty budget settings`() = runTest(dispatcher) {
        // Prepare
        val expected = BudgetSettings(null, null)

        // Do
        val actual = repository.observeBudgetSettings().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currency and start month set EXPECT they are observed`() = runTest(dispatcher) {
        // Prepare
        val expected = BudgetSettings(CurrencyCode("AMD"), YearMonth(2026, 12))

        // Do
        repository.setMainCurrency(CurrencyCode("USD"))
        repository.setMainCurrency(CurrencyCode("AMD"))
        repository.setBudgetStartMonth(YearMonth(2026, 12))
        val actual = repository.observeBudgetSettings().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN setting changed by another author EXPECT creator kept as author`() = runTest(dispatcher) {
        // Prepare
        val expected = authorId.value.toString()
        repository.setMainCurrency(CurrencyCode("USD"))
        currentAuthor = otherAuthorId

        // Do
        repository.setMainCurrency(CurrencyCode("AMD"))
        val actual = database.settingQueries.selectSetting("main_currency").executeAsOne().author_id

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing imported EXPECT no last import time`() = runTest(dispatcher) {
        // Prepare
        val expected: Instant? = null

        // Do
        val actual = repository.observeLastImportAt().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last import time set twice EXPECT latest one observed`() = runTest(dispatcher) {
        // Prepare
        val expected: Instant? = Instant.fromEpochMilliseconds(1_800_000_000_000)

        // Do
        repository.setLastImportAt(Instant.fromEpochMilliseconds(1_750_000_000_000))
        repository.setLastImportAt(Instant.fromEpochMilliseconds(1_800_000_000_000))
        val actual = repository.observeLastImportAt().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last import time set EXPECT budget settings unchanged`() = runTest(dispatcher) {
        // Prepare
        val expected = BudgetSettings(null, null)

        // Do
        repository.setLastImportAt(Instant.fromEpochMilliseconds(1_750_000_000_000))
        val actual = repository.observeBudgetSettings().first()

        // Check
        assertEquals(expected, actual)
    }
}
