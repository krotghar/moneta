package app.moneytracker.feature.operations.entry.di

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.rates.Conversion
import app.moneytracker.core.rates.RateConverter
import app.moneytracker.core.rates.RateTable
import app.moneytracker.feature.operations.deletion.di.deletionModule
import app.moneytracker.feature.operations.entry.EntryViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.datetime.LocalDate
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

class EntryModuleTest {

    @Test
    fun `WHEN entry module loaded EXPECT view model resolves for a new and for an existing operation`() {
        // Prepare
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = StandardTestDispatcher()
            override fun createDriver(): SqlDriver = JdbcSqliteDriver(
                JdbcSqliteDriver.IN_MEMORY,
                Properties().apply { put("foreign_keys", "true") },
                MoneyTrackerDatabase.Schema,
            )
        }
        val rates = module {
            single<RateConverter> {
                object : RateConverter {
                    override suspend fun convert(amount: Money, target: CurrencyCode, date: LocalDate): Conversion =
                        Conversion.MissingRate(target, date)

                    override suspend fun table(currencies: Set<CurrencyCode>, until: LocalDate): RateTable =
                        throw UnsupportedOperationException("not used by the entry screen")
                }
            }
        }
        val application = koinApplication { modules(databaseModule(platform), rates, deletionModule, entryModule) }
        val koin = application.koin
        val expected = 2

        // Do
        val resolved = listOf(
            koin.get<EntryViewModel> { parametersOf(null) },
            koin.get<EntryViewModel> { parametersOf(OperationId(Uuid.parse("00000000-0000-0000-0000-000000000001"))) },
        )
        val actual = resolved.size
        application.close()

        // Check
        assertEquals(expected, actual)
    }
}
