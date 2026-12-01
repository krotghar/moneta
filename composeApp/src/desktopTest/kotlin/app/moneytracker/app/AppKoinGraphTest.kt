package app.moneytracker.app

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.app.di.featureModules
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.BankRateRepository
import app.moneytracker.core.model.repository.BudgetRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.ExchangeRateRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.PayeeRepository
import app.moneytracker.core.model.repository.RecurringOperationRepository
import app.moneytracker.core.model.repository.SettingsRepository
import app.moneytracker.core.model.repository.TagRepository
import app.moneytracker.core.rates.AmountPrefill
import app.moneytracker.core.rates.BankRatesRefresher
import app.moneytracker.core.rates.ManualRates
import app.moneytracker.core.rates.RateConverter
import app.moneytracker.core.rates.RatesHistoryLoader
import app.moneytracker.core.rates.RatesRefresher
import app.moneytracker.core.rates.di.ratesModule
import app.moneytracker.feature.backup.settings.BackupViewModel
import app.moneytracker.imports.zenmoney.ZenmoneyImporter
import app.moneytracker.imports.zenmoney.ZenmoneyTokenStore
import app.moneytracker.imports.zenmoney.di.zenmoneyModule
import app.moneytracker.imports.zenmoney.rates.HistoricalRatesLoader
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import org.koin.dsl.koinApplication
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
                MoneyTrackerDatabase.Schema,
            )
        }
        val application = koinApplication {
            modules(listOf(appModule, databaseModule(platform), ratesModule, zenmoneyModule) + featureModules)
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
                MoneyTrackerDatabase.Schema,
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
}
