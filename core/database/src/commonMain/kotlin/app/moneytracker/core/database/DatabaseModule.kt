package app.moneytracker.core.database

import app.cash.sqldelight.db.SqlDriver
import app.moneytracker.core.database.internal.LocalAuthorProvider
import app.moneytracker.core.database.internal.RandomIdGenerator
import app.moneytracker.core.database.internal.RecordWriter
import app.moneytracker.core.database.repository.SqlAccountRepository
import app.moneytracker.core.database.repository.SqlBankRateRepository
import app.moneytracker.core.database.repository.SqlBudgetRepository
import app.moneytracker.core.database.repository.SqlCategoryRepository
import app.moneytracker.core.database.repository.SqlExchangeRateRepository
import app.moneytracker.core.database.repository.SqlHiddenRecurringPatternRepository
import app.moneytracker.core.database.repository.SqlOperationRepository
import app.moneytracker.core.database.repository.SqlPayeeRepository
import app.moneytracker.core.database.repository.SqlRecurringOperationRepository
import app.moneytracker.core.database.repository.SqlSettingsRepository
import app.moneytracker.core.database.repository.SqlTagRepository
import app.moneytracker.core.model.common.AppCalendar
import app.moneytracker.core.model.common.AuthorProvider
import app.moneytracker.core.model.common.ClockTodaySource
import app.moneytracker.core.model.common.IdGenerator
import app.moneytracker.core.model.common.TodaySource
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.BankRateRepository
import app.moneytracker.core.model.repository.BudgetRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.ExchangeRateRepository
import app.moneytracker.core.model.repository.HiddenRecurringPatternRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.PayeeRepository
import app.moneytracker.core.model.repository.RecurringOperationRepository
import app.moneytracker.core.model.repository.SettingsRepository
import app.moneytracker.core.model.repository.TagRepository
import org.koin.core.module.Module
import org.koin.dsl.module
import org.koin.dsl.onClose
import kotlin.time.Clock

fun databaseModule(platform: DatabasePlatform): Module = module {
    single<SqlDriver> { platform.createDriver() } onClose { it?.close() }
    single { MoneyTrackerDatabase(get()) }
    single<Clock> { Clock.System }
    single<TodaySource> { ClockTodaySource(get(), AppCalendar.timeZone) }
    single<IdGenerator> { RandomIdGenerator }
    single<AuthorProvider> { LocalAuthorProvider(get(), get()) }
    single { RecordWriter(get(), get(), get(), platform.dispatcher) }
    single<AccountRepository> { SqlAccountRepository(get(), get(), get(), platform.dispatcher) }
    single<CategoryRepository> { SqlCategoryRepository(get(), get(), get(), platform.dispatcher) }
    single<PayeeRepository> { SqlPayeeRepository(get(), get(), get(), platform.dispatcher) }
    single<TagRepository> { SqlTagRepository(get(), get(), get(), platform.dispatcher) }
    single<OperationRepository> { SqlOperationRepository(get(), get(), get(), platform.dispatcher) }
    single<RecurringOperationRepository> { SqlRecurringOperationRepository(get(), get(), get(), platform.dispatcher) }
    single<BudgetRepository> { SqlBudgetRepository(get(), get(), get(), platform.dispatcher) }
    single<ExchangeRateRepository> { SqlExchangeRateRepository(get(), get(), get(), platform.dispatcher) }
    single<BankRateRepository> { SqlBankRateRepository(get(), platform.dispatcher) }
    single<HiddenRecurringPatternRepository> { SqlHiddenRecurringPatternRepository(get(), get(), platform.dispatcher) }
    single<SettingsRepository> { SqlSettingsRepository(get(), get(), platform.dispatcher) }
}
