package app.moneytracker.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.internal.RecordWriter
import app.moneytracker.core.database.repository.SqlHiddenRecurringPatternRepository
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.recurring.RecurringPatternKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val NOW = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))
private val netflix = RecurringPatternKey("-|netflix|USD|MONTH")

class HiddenRecurringPatternRepositoryTest {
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
    private val repository = SqlHiddenRecurringPatternRepository(database, writer, dispatcher)

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @Test
    fun `WHEN pattern hidden EXPECT it is observed`() = runTest(dispatcher) {
        // Prepare
        val expected = setOf(netflix)

        // Do
        repository.hide(netflix)
        val actual = repository.observeHidden().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pattern unhidden EXPECT it is not observed`() = runTest(dispatcher) {
        // Prepare
        repository.hide(netflix)
        val expected = emptySet<RecurringPatternKey>()

        // Do
        repository.unhide(netflix)
        val actual = repository.observeHidden().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pattern hidden after unhide EXPECT it is observed again from one row`() = runTest(dispatcher) {
        // Prepare
        repository.hide(netflix)
        repository.unhide(netflix)
        val expected = setOf(netflix) to 1

        // Do
        repository.hide(netflix)
        val actual = repository.observeHidden().first() to database.hiddenRecurringPatternQueries.selectByKey(netflix.value).executeAsList().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pattern hidden twice EXPECT one change log entry`() = runTest(dispatcher) {
        // Prepare
        val expected = listOf(
            Change_log(1, "HIDDEN_RECURRING_PATTERN", netflix.value, "CREATE", NOW.toEpochMilliseconds(), 0),
        )

        // Do
        repository.hide(netflix)
        repository.hide(netflix)
        val actual = database.changeLogQueries.selectAll().executeAsList()

        // Check
        assertEquals(expected, actual)
    }
}
