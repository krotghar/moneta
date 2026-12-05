package app.moneta.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.internal.LocalBudgetTreeNotice
import java.util.Properties
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class LocalBudgetTreeNoticeTest {
    private val dispatcher = StandardTestDispatcher()
    private val driver = JdbcSqliteDriver(
        JdbcSqliteDriver.IN_MEMORY,
        Properties().apply { put("foreign_keys", "true") },
        MonetaDatabase.Schema,
    )
    private val database = MonetaDatabase(driver)
    private val notice = LocalBudgetTreeNotice(database, dispatcher)

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @Test
    fun `WHEN nothing stored EXPECT notice is not seen`() = runTest(dispatcher) {
        // Prepare
        val expected = false

        // Do
        val actual = notice.observeSeen().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN notice marked seen EXPECT it is observed as seen`() = runTest(dispatcher) {
        // Prepare
        val expected = true

        // Do
        notice.markSeen()
        val actual = notice.observeSeen().first()

        // Check
        assertEquals(expected, actual)
    }
}
