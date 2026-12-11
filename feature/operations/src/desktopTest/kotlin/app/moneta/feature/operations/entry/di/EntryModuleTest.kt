package app.moneta.feature.operations.entry.di

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.PlannerExpectedRecurring
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.account.AccountId
import app.moneta.core.rates.AmountPrefill
import app.moneta.core.rates.BankRatesRefresher
import app.moneta.core.rates.BankRefreshResult
import app.moneta.core.rates.Conversion
import app.moneta.core.rates.PrefillDirection
import app.moneta.core.rates.PrefillResult
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.RateTable
import app.moneta.feature.operations.deletion.di.deletionModule
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.feature.operations.entry.EntryTarget
import app.moneta.feature.operations.entry.EntryViewModel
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
    fun `WHEN entry module loaded EXPECT view model resolves for a new operation, an existing one and a recurring rule`() {
        // Prepare
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = StandardTestDispatcher()
            override fun createDriver(): SqlDriver = JdbcSqliteDriver(
                JdbcSqliteDriver.IN_MEMORY,
                Properties().apply { put("foreign_keys", "true") },
                MonetaDatabase.Schema,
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
            single<AmountPrefill> {
                object : AmountPrefill {
                    override suspend fun prefill(accountId: AccountId, original: Money, date: LocalDate, direction: PrefillDirection): PrefillResult =
                        PrefillResult.MissingRate(original.currency, date)
                }
            }
            single {
                BudgetService(
                    settings = get(), accounts = get(), categories = get(), operations = get(), budget = get(), rates = get(),
                    expectedRecurring = PlannerExpectedRecurring(get(), get()), recurringPlanner = get(), today = get(),
                    computeDispatcher = platform.dispatcher,
                )
            }
            single<BankRatesRefresher> {
                object : BankRatesRefresher {
                    override suspend fun refresh(): BankRefreshResult = BankRefreshResult.NothingToTrack

                    override suspend fun refreshIfStale(): BankRefreshResult = BankRefreshResult.NothingToTrack
                }
            }
        }
        val application = koinApplication { modules(databaseModule(platform), rates, deletionModule, entryModule) }
        val koin = application.koin
        val expected = 3

        // Do
        val resolved = listOf(
            koin.get<EntryViewModel> { parametersOf(EntryTarget.New) },
            koin.get<EntryViewModel> { parametersOf(EntryTarget.Edit(OperationId(Uuid.parse("00000000-0000-0000-0000-000000000001")))) },
            koin.get<EntryViewModel> {
                parametersOf(EntryTarget.Post(RecurringOperationId(Uuid.parse("00000000-0000-0000-0000-000000000002")), LocalDate(2026, 11, 28)))
            },
        )
        val actual = resolved.size
        application.close()

        // Check
        assertEquals(expected, actual)
    }
}
