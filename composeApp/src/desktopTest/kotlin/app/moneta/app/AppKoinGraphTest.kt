package app.moneta.app

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.app.di.featureModules
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.DesktopDatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.common.AppUpdates
import app.moneta.core.model.common.SyncControl
import app.moneta.core.model.common.ProblemReports
import app.moneta.core.model.common.SyncServerAddress
import app.moneta.core.model.common.SyncSummary
import app.moneta.core.model.common.UpdateServerAddress
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BankRateRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.rates.AmountPrefill
import app.moneta.core.rates.BankRatesRefresher
import app.moneta.core.rates.ManualRates
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.RatesHistoryLoader
import app.moneta.core.rates.RatesRefresher
import app.moneta.core.rates.di.ratesModule
import app.moneta.feature.backup.settings.BackupViewModel
import app.moneta.feature.backup.settings.ColorSourcePreference
import app.moneta.feature.update.UpdateController
import app.moneta.imports.zenmoney.ZenmoneyImporter
import app.moneta.imports.zenmoney.ZenmoneyTokenStore
import app.moneta.imports.zenmoney.rates.HistoricalRatesLoader
import app.moneta.sync.client.di.syncModule
import app.moneta.sync.client.engine.SyncEngine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.io.File
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals

class AppKoinGraphTest {

    @Test
    fun `WHEN app modules loaded with in-memory database EXPECT all repositories and rates services resolve`() {
        // Prepare
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = StandardTestDispatcher()
            override fun createDriver(): SqlDriver = JdbcSqliteDriver(
                JdbcSqliteDriver.IN_MEMORY,
                Properties().apply { put("foreign_keys", "true") },
                MonetaDatabase.Schema,
            )
        }
        val application = koinApplication {
            modules(listOf(appModule, databaseModule(platform), ratesModule) + featureModules + platformAppModules)
        }
        val koin = application.koin
        val expected = 19

        // Do
        val resolved = listOf(
            koin.get<AccountRepository>(),
            koin.get<CategoryRepository>(),
            koin.get<PayeeRepository>(),
            koin.get<TagRepository>(),
            koin.get<OperationRepository>(),
            koin.get<RecurringOperationRepository>(),
            koin.get<BudgetRepository>(),
            koin.get<ExchangeRateRepository>(),
            koin.get<SettingsRepository>(),
            koin.get<RatesRefresher>(),
            koin.get<RatesHistoryLoader>(),
            koin.get<ManualRates>(),
            koin.get<RateConverter>(),
            koin.get<BankRateRepository>(),
            koin.get<BankRatesRefresher>(),
            koin.get<AmountPrefill>(),
            koin.get<HistoricalRatesLoader>(),
            koin.get<ZenmoneyImporter>(),
            koin.get<ZenmoneyTokenStore>(),
        )
        val actual = resolved.size
        application.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN app modules loaded without platform modules EXPECT backup view model resolves`() {
        // Prepare
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = StandardTestDispatcher()
            override fun createDriver(): SqlDriver = JdbcSqliteDriver(
                JdbcSqliteDriver.IN_MEMORY,
                Properties().apply { put("foreign_keys", "true") },
                MonetaDatabase.Schema,
            )
        }
        val application = koinApplication {
            modules(listOf(appModule, databaseModule(platform), ratesModule) + featureModules)
        }
        val expected = BackupViewModel::class

        // Do
        val actual = application.koin.get<BackupViewModel>()::class
        application.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN app modules loaded with sync EXPECT update controller resolves and no address without family`() = runTest {
        // Prepare
        val databaseFile = File.createTempFile("moneta-graph", ".db")
        val platform = DesktopDatabasePlatform(databaseFile)
        val application = koinApplication {
            modules(listOf(appModule, databaseModule(platform), ratesModule, syncModule) + featureModules)
        }
        val expected = listOf<Any?>(UpdateController::class, null, true, true, true)

        // Do
        val controller = application.koin.get<UpdateController>()
        val address = application.koin.get<SyncServerAddress>()
        val actual = listOf(
            controller::class,
            address.current(),
            application.koin.get<AppUpdates>() is AppUpdates,
            application.koin.get<SyncSummary>() is SyncSummary,
            application.koin.get<SyncControl>() is SyncControl,
        )
        application.close()
        databaseFile.delete()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN our update server is bound and there is no family EXPECT no sync server address and the report form of our server`() = runTest {
        // Prepare
        val databaseFile = File.createTempFile("moneta-graph-update", ".db")
        val platform = DesktopDatabasePlatform(databaseFile)
        val application = koinApplication {
            modules(
                listOf(appModule, databaseModule(platform), ratesModule, syncModule, module { single<UpdateServerAddress> { UpdateServerAddress { "https://sync.our.example.invalid" } } }) +
                    featureModules,
            )
        }
        val expected = listOf<String?>(null, "https://issue.our.example.invalid/")

        // Do
        val actual = listOf(application.koin.get<SyncServerAddress>().current(), application.koin.get<ProblemReports>().formUrl())
        application.close()
        databaseFile.delete()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN app graph started for the process EXPECT global context serves sync engine and color preference`() {
        // Prepare
        val databaseFile = File.createTempFile("moneta-process-graph", ".db")
        val expected = listOf(true, true)

        // Do
        startAppKoin(DesktopDatabasePlatform(databaseFile))
        val actual = try {
            val koin = GlobalContext.get()
            listOf(koin.getOrNull<SyncEngine>() != null, koin.getOrNull<ColorSourcePreference>() != null)
        } finally {
            stopKoin()
            databaseFile.delete()
        }

        // Check
        assertEquals(expected, actual)
    }
}
