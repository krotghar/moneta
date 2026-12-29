package app.moneta.core.database

import app.cash.sqldelight.db.SqlDriver
import app.moneta.core.database.internal.LocalAuthorProvider
import app.moneta.core.database.internal.LocalBudgetTreeNotice
import app.moneta.core.database.internal.LocalDefaultAccountPreference
import app.moneta.core.database.internal.LocalReminderStore
import app.moneta.core.database.internal.OperationJournal
import app.moneta.core.database.internal.OperationJournalDriver
import app.moneta.core.database.internal.RandomIdGenerator
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.repository.SqlAccountRepository
import app.moneta.core.database.repository.SqlBankRateRepository
import app.moneta.core.database.repository.SqlBudgetRepository
import app.moneta.core.database.repository.SqlCategoryRepository
import app.moneta.core.database.repository.SqlExchangeRateRepository
import app.moneta.core.database.repository.SqlHiddenRecurringPatternRepository
import app.moneta.core.database.repository.SqlOperationRepository
import app.moneta.core.database.repository.SqlPayeeRepository
import app.moneta.core.database.repository.SqlRecurringOperationRepository
import app.moneta.core.database.repository.SqlSavingsGoalRepository
import app.moneta.core.database.repository.SqlSettingsRepository
import app.moneta.core.database.repository.SqlTagRepository
import app.moneta.core.model.common.AppCalendar
import app.moneta.core.model.common.AuthorProvider
import app.moneta.core.model.common.BudgetTreeNotice
import app.moneta.core.model.common.ClockTodaySource
import app.moneta.core.model.common.DefaultAccountPreference
import app.moneta.core.model.common.IdGenerator
import app.moneta.core.model.common.ReminderStore
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.account.goal.AccountGoalAdopter
import app.moneta.core.model.recurring.FutureOperationConverter
import app.moneta.core.model.recurring.KeptPayments
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BankRateRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.HiddenRecurringPatternRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.repository.TagRepository
import org.koin.core.module.Module
import org.koin.dsl.module
import org.koin.dsl.onClose
import kotlin.time.Clock

fun databaseModule(platform: DatabasePlatform): Module = module {
    single<DatabasePlatform> { platform }
    single { OperationJournal() }
    single<SqlDriver> { OperationJournalDriver(platform.createDriver(), get()) } onClose { it?.close() }
    single { MonetaDatabase(get()) }
    single<Clock> { Clock.System }
    single<TodaySource> { ClockTodaySource(get(), AppCalendar.timeZone) }
    single<IdGenerator> { RandomIdGenerator }
    single<AuthorProvider> { LocalAuthorProvider(get(), get()) }
    single { RecordWriter(get(), get(), get(), platform.dispatcher) }
    single { RecurringPlanner(get(), get()) }
    single { FutureOperationConverter(get(), get(), get()) }
    single { KeptPayments(get(), get()) }
    single<AccountRepository> { SqlAccountRepository(get(), get(), get(), platform.dispatcher) }
    single<CategoryRepository> { SqlCategoryRepository(get(), get(), get(), platform.dispatcher) }
    single<PayeeRepository> { SqlPayeeRepository(get(), get(), get(), platform.dispatcher) }
    single<TagRepository> { SqlTagRepository(get(), get(), get(), platform.dispatcher) }
    single<OperationRepository> { SqlOperationRepository(get(), get(), get(), platform.dispatcher, journal = get()) }
    single<RecurringOperationRepository> { SqlRecurringOperationRepository(get(), get(), get(), platform.dispatcher) }
    single<BudgetRepository> { SqlBudgetRepository(get(), get(), get(), platform.dispatcher) }
    single<ExchangeRateRepository> { SqlExchangeRateRepository(get(), get(), get(), platform.dispatcher) }
    single<BankRateRepository> { SqlBankRateRepository(get(), platform.dispatcher) }
    single<HiddenRecurringPatternRepository> { SqlHiddenRecurringPatternRepository(get(), get(), platform.dispatcher) }
    single<SavingsGoalRepository> { SqlSavingsGoalRepository(get(), get(), get(), platform.dispatcher) }
    single { AccountGoalAdopter(get(), get()) }
    single<SettingsRepository> { SqlSettingsRepository(get(), get(), platform.dispatcher) }
    single<DefaultAccountPreference> { LocalDefaultAccountPreference(get(), platform.dispatcher) }
    single<ReminderStore> { LocalReminderStore(get(), platform.dispatcher) }
    single<BudgetTreeNotice> { LocalBudgetTreeNotice(get(), platform.dispatcher) }
}
