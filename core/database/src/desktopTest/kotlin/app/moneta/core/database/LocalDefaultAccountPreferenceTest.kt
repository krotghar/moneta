package app.moneta.core.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.internal.LocalDefaultAccountPreference
import app.moneta.core.model.account.AccountId
import java.util.Properties
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.uuid.Uuid

private val cash = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000012"))

class LocalDefaultAccountPreferenceTest {
    private val dispatcher = StandardTestDispatcher()
    private val driver = JdbcSqliteDriver(
        JdbcSqliteDriver.IN_MEMORY,
        Properties().apply { put("foreign_keys", "true") },
        MonetaDatabase.Schema,
    )
    private val database = MonetaDatabase(driver)
    private val preference = LocalDefaultAccountPreference(database, dispatcher)

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @Test
    fun `WHEN nothing stored EXPECT null`() = runTest(dispatcher) {
        // Prepare

        // Do
        val actual = preference.observe().first()

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN account set EXPECT it observed`() = runTest(dispatcher) {
        // Prepare
        val expected = cash

        // Do
        preference.set(cash)
        val actual = preference.observe().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN stored value is not an id EXPECT null`() = runTest(dispatcher) {
        // Prepare
        database.settingQueries.upsertLocal(LocalStateKeys.DEFAULT_ACCOUNT, "broken")

        // Do
        val actual = preference.observe().first()

        // Check
        assertNull(actual)
    }
}
