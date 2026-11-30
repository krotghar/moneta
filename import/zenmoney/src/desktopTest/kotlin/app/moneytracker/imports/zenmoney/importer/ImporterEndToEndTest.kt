package app.moneytracker.imports.zenmoney.importer

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.BudgetRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.PayeeRepository
import app.moneytracker.core.model.repository.RecurringOperationRepository
import app.moneytracker.core.model.repository.SettingsRepository
import app.moneytracker.core.model.repository.TagRepository
import app.moneytracker.imports.zenmoney.dto.ZenAccount
import app.moneytracker.imports.zenmoney.dto.ZenAmount
import app.moneytracker.imports.zenmoney.dto.ZenBudget
import app.moneytracker.imports.zenmoney.dto.ZenInstrument
import app.moneytracker.imports.zenmoney.dto.ZenMerchant
import app.moneytracker.imports.zenmoney.dto.ZenTag
import app.moneytracker.imports.zenmoney.dto.ZenTransaction
import app.moneytracker.imports.zenmoney.dto.ZenUser
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.mapper.DefaultZenmoneyMapper
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.ImportReport
import app.moneytracker.imports.zenmoney.model.SkipReason
import app.moneytracker.imports.zenmoney.rates.UnavailableHistoricalRates
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import org.koin.core.Koin
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

private val firstRunTime = Instant.parse("2026-11-30T10:00:00Z")
private const val zenOldSeconds = 1_767_225_600L

private val syntheticDiff = ZenmoneyDiff(
    instrument = listOf(ZenInstrument(1, "AMD")),
    user = listOf(ZenUser(id = 1, parent = null, currency = 1)),
    account = listOf(
        ZenAccount(
            id = "a-cash", title = "Cash", type = "cash", instrument = 1, inBalance = true,
            startBalance = ZenAmount("1000"), balance = ZenAmount("1700"),
        ),
        ZenAccount(
            id = "a-empty", title = "Empty", type = "cash", instrument = 1, inBalance = true,
            startBalance = ZenAmount("5"), balance = ZenAmount("5"),
        ),
    ),
    tag = listOf(
        ZenTag(id = "t-food", title = "Food", showOutcome = true),
        ZenTag(id = "t-salary", title = "Salary", showIncome = true),
    ),
    merchant = listOf(ZenMerchant(id = "m-shop", title = "Shop")),
    budget = listOf(
        ZenBudget(tag = "t-food", date = "2026-10-01", income = ZenAmount("0"), outcome = ZenAmount("500")),
        ZenBudget(tag = "t-food", date = "2026-11-01", income = ZenAmount("0"), outcome = ZenAmount("100")),
    ),
    transaction = listOf(
        ZenTransaction(
            id = "tx-expense", date = "2026-10-05", created = zenOldSeconds, changed = zenOldSeconds,
            income = ZenAmount("0"), outcome = ZenAmount("300"),
            incomeAccount = "a-cash", outcomeAccount = "a-cash", incomeInstrument = 1, outcomeInstrument = 1,
            tag = listOf("t-food"), merchant = "m-shop",
        ),
        ZenTransaction(
            id = "tx-income", date = "2026-10-06", created = zenOldSeconds, changed = zenOldSeconds,
            income = ZenAmount("1000"), outcome = ZenAmount("0"),
            incomeAccount = "a-cash", outcomeAccount = "a-cash", incomeInstrument = 1, outcomeInstrument = 1,
            tag = listOf("t-salary"), payee = "Employer",
        ),
    ),
)

class ImporterEndToEndTest {
    private var now = firstRunTime
    private val clock = object : Clock {
        override fun now(): Instant = now
    }
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = Dispatchers.Unconfined
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MoneyTrackerDatabase.Schema,
        )
    }
    private val application = koinApplication {
        modules(databaseModule(platform), module { single<Clock> { clock } })
    }
    private val koin: Koin = application.koin

    @AfterTest
    fun tearDown() {
        application.close()
    }

    private suspend fun runImport(): ImportReport = DefaultZenmoneyImporter(
        DefaultZenmoneyMapper(),
        koin.get<AccountRepository>(),
        koin.get<CategoryRepository>(),
        koin.get<TagRepository>(),
        koin.get<PayeeRepository>(),
        koin.get<RecurringOperationRepository>(),
        koin.get<OperationRepository>(),
        koin.get<BudgetRepository>(),
        koin.get<SettingsRepository>(),
        UnavailableHistoricalRates,
        clock,
        TimeZone.UTC,
    ).import(syntheticDiff, emptySet()) {}

    @Test
    fun `WHEN first import of mapped diff EXPECT no balance mismatches`() = runTest {
        // Prepare
        val expected = 0

        // Do
        val actual = runImport().balanceMismatches.size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN same diff imported a day later EXPECT nothing created`() = runTest {
        // Prepare
        runImport()
        now = firstRunTime + 1.days
        val expected = EntityKind.entries.associateWith { 0 }

        // Do
        val actual = runImport().entities.mapValues { it.value.created }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN same diff imported a day later EXPECT no local edit newer reported`() = runTest {
        // Prepare
        runImport()
        now = firstRunTime + 1.days
        val expected = 0

        // Do
        val actual = runImport().entities.values.sumOf { it.skipped[SkipReason.LOCAL_EDIT_NEWER] ?: 0 }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN same diff imported a day later EXPECT no account kept local`() = runTest {
        // Prepare
        runImport()
        now = firstRunTime + 1.days
        val expected = 0

        // Do
        val actual = runImport().entities.values.sumOf { it.skipped[SkipReason.ACCOUNT_KEPT_LOCAL] ?: 0 }

        // Check
        assertEquals(expected, actual)
    }
}
