package app.moneta.ios

import app.moneta.core.analytics.AnalyticsService
import app.moneta.core.analytics.di.newAnalyticsModule
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.ExpectedRecurringSource
import app.moneta.core.budget.PlannerExpectedRecurring
import app.moneta.core.database.IosDatabasePlatform
import app.moneta.core.database.databaseModule
import app.moneta.core.model.account.goal.AccountGoalAdopter
import app.moneta.core.model.common.AppVersion
import app.moneta.core.model.common.AuthorDirectory
import app.moneta.core.model.common.ConnectorSignIn
import app.moneta.core.model.common.DefaultAccountPreference
import app.moneta.core.model.common.EnvelopeRelease
import app.moneta.core.model.common.ProblemReports
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.common.WebSignIn
import app.moneta.core.model.recurring.FutureOperationConverter
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.HiddenRecurringPatternRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.rates.AmountPrefill
import app.moneta.core.rates.ManualRates
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.RatesRefresher
import app.moneta.core.rates.TrackedCurrencies
import app.moneta.core.rates.di.newRatesModule
import app.moneta.sync.client.KeychainException
import app.moneta.sync.client.SyncScheduler
import app.moneta.sync.client.di.syncModule
import app.moneta.sync.client.engine.SyncEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.koin.core.module.Module
import org.koin.dsl.bind
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/**
 * The shared code of the iOS app: one instance per process, made before any screen or background task.
 * The database lies in [databaseDirectory]; by default in the app's own `Application Support`.
 */
class MonetaCore(databaseDirectory: String?, appVersion: String?) {
    private val application = koinApplication {
        modules(
            databaseModule(databaseDirectory?.let(::IosDatabasePlatform) ?: IosDatabasePlatform()), newRatesModule(), newAnalyticsModule(), syncModule, budgetModule(),
            module { single<AppVersion> { AppVersion { appVersion } } },
        )
    }
    private val koin = application.koin

    val accounts: AccountRepository by koin.inject()
    val operations: OperationRepository by koin.inject()
    val recurring: RecurringOperationRepository by koin.inject()
    val categories: CategoryRepository by koin.inject()
    val payees: PayeeRepository by koin.inject()
    val tags: TagRepository by koin.inject()
    val allocations: BudgetRepository by koin.inject()
    val goals: SavingsGoalRepository by koin.inject()
    val hiddenPatterns: HiddenRecurringPatternRepository by koin.inject()
    val settings: SettingsRepository by koin.inject()
    val defaultAccount: DefaultAccountPreference by koin.inject()
    val today: TodaySource by koin.inject()

    val budget: BudgetService by koin.inject()
    val planner: RecurringPlanner by koin.inject()
    val analytics: AnalyticsService by koin.inject()

    val rates: RateConverter by koin.inject()
    val ratesRefresher: RatesRefresher by koin.inject()
    val manualRates: ManualRates by koin.inject()
    val currencies: TrackedCurrencies by koin.inject()
    val amountPrefill: AmountPrefill by koin.inject()

    val sync: SyncEngine by koin.inject()
    val syncScheduler: SyncScheduler by koin.inject()
    val authors: AuthorDirectory by koin.inject()
    val webSignIn: WebSignIn by koin.inject()
    val connectorSignIn: ConnectorSignIn by koin.inject()
    val problemReports: ProblemReports by koin.inject()

    /** Sync, rates and the local writers; suspends while the app is open. Without `@Throws` a failure would end the process, not reach Swift. */
    @Throws(Exception::class)
    suspend fun run(): Unit = coroutineScope {
        try {
            sync.forgetOrphanToken()
        } catch (_: KeychainException) {
            // Left for the next start.
        }
        launch { ratesRefresher.refreshIfStale() }
        launch { syncScheduler.run() }
        launch { koin.get<FutureOperationConverter>().run() }
        launch { koin.get<AccountGoalAdopter>().run() }
    }

    /** One background cycle, as `SyncWorker` on Android: `true` when it brought changes or failed halfway, so the widgets must be redrawn. */
    @Throws(Exception::class)
    suspend fun syncInBackground(): Boolean {
        sync.load()
        sync.capture()
        val result = sync.syncOnce()
        return result.received > 0 || !result.ok
    }

    fun close() = application.close()
}

private fun budgetModule(): Module = module {
    single<ExpectedRecurringSource> { PlannerExpectedRecurring(get(), get()) }
    single {
        BudgetService(
            settings = get(),
            accounts = get(),
            categories = get(),
            operations = get(),
            budget = get(),
            rates = get(),
            expectedRecurring = get(),
            recurringPlanner = get(),
            today = get(),
            computeDispatcher = Dispatchers.Default,
        )
    } bind EnvelopeRelease::class
}
