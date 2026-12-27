package app.moneta.feature.accounts.logic

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.undo.UndoRefused
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.repository.AccountRepository
import app.moneta.feature.accounts.AMD
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val opened = LocalDate(2026, 1, 31)

/** The day 31 and a term in years are what the form cannot write back. */
private val importedTerms = LoanTerms(FixedDecimal.parse("9"), opened, 2, PeriodUnit.YEAR, true, 1, PeriodUnit.MONTH)
private val imported = AccountInput("Вклад", AccountType.DEPOSIT, AMD, false, false, 100_000, opened, importedTerms)

@OptIn(ExperimentalCoroutinesApi::class)
class AccountUndoTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@AccountUndoTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val accounts = application.koin.get<AccountRepository>()

    @AfterTest
    fun tearDown() {
        application.close()
    }

    @Test
    fun `WHEN the family changed another field EXPECT only the edited one put back`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(imported)
        val before = accounts.observeAccount(id).first()!!.state()
        accounts.update(id, imported.copy(name = "На ремонт"))
        val after = accounts.observeAccount(id).first()!!.state()
        accounts.updateCountInSavings(id, false)
        val expected = before.copy(countInSavings = false)

        // Do
        undoAccountEdit(accounts, id, before, after)
        val actual = accounts.observeAccount(id).first()!!.state()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family changed the edited field EXPECT refusal and nothing written`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(imported)
        val before = accounts.observeAccount(id).first()!!.state()
        val after = before.copy(name = "На ремонт", inBudget = true)
        accounts.update(id, imported.copy(name = "На отпуск", inBudget = true))
        val expected = accounts.observeAccount(id).first()!!.state()

        // Do
        assertFailsWith<UndoRefused> { undoAccountEdit(accounts, id, before, after) }
        val actual = accounts.observeAccount(id).first()!!.state()

        // Check
        assertEquals(expected, actual)
    }
}
