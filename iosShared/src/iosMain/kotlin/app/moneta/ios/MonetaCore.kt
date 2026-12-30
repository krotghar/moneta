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
import app.moneta.core.model.recurring.KeptPayments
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
import app.moneta.sync.client.KeychainSyncTokenStore
import app.moneta.sync.client.SyncScheduler
import app.moneta.sync.client.SyncTokenStore
import app.moneta.sync.client.di.newSyncModule
import app.moneta.sync.client.engine.SyncEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.Koin
import org.koin.core.context.startKoin
import org.koin.core.module.Module
import org.koin.dsl.bind
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.minutes

/**
 * The shared code of the iOS app: one instance per process, made before any screen or background task.
 * The database lies in [databaseDirectory]; by default in the app's own `Application Support`.
 * The name of the directory is a part of the name of the sync token in the Keychain. [screens] — the modules of the screens, which may
 * replace what is here.
 */
class MonetaCore(databaseDirectory: String?, appVersion: String?, screens: List<Module> = emptyList()) {
    private val application = koinApplication {
        modules(
            databaseModule(databaseDirectory?.let(::IosDatabasePlatform) ?: IosDatabasePlatform()), newRatesModule(), newAnalyticsModule(), newSyncModule(), budgetModule(),
            module {
                single<AppVersion> { AppVersion { appVersion } }
                single<SyncTokenStore> { KeychainSyncTokenStore(tokenService(databaseDirectory)) }
            },
        )
        modules(screens)
    }
    val koin: Koin = application.koin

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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var working = false

    /** Called while iOS still gives time, before the app is suspended and after a background synchronization: the widgets. */
    var beforeRest: suspend () -> Unit = {}

    /** The work or the parking begun last; each begins with the end of the one before, so two never go at once. */
    private var last: Job? = null

    /** The graph for the Compose screens that ask for it by themselves; once per process. */
    fun shareGraph() {
        startKoin(application)
    }

    /** Opens the database, migrating it first; the repositories do the same on first use, but a failure there ends the process. */
    @Throws(Exception::class)
    suspend fun open() {
        accounts.observeAccounts(includeArchived = true).first()
    }

    /** Sync, rates and the local writers until [park] or [close]; called again, does nothing. On the main thread, as [park]. */
    fun start() {
        if (working) return
        working = true
        follow {
            launch { keepRunning { sync.forgetOrphanToken() } }
            launch { keepRunning { syncScheduler.run() } }
            launch { keepRunning { ratesRefresher.refreshIfStale() } }
            launch { keepRunning { koin.get<FutureOperationConverter>().run() } }
            launch { keepRunning { koin.get<KeptPayments>().run() } }
            launch { keepRunning { koin.get<AccountGoalAdopter>().run() } }
        }
    }

    /**
     * The app leaves the screen: stops the work and sends the edits that wait. iOS ends a process it suspends while the file of the shared
     * database is locked, so the app asks for time until [onEnd]. [onEnd] is always called once, also when [start] or [Parking.cancel] cuts
     * this short; it may come on any thread.
     */
    fun park(onEnd: () -> Unit): Parking {
        working = false
        val job = follow {
            quietly { beforeRest() }
            // Without a network the edits stay in the queue for the next start.
            quietly {
                if (sync.hasUnsentChanges()) {
                    sync.sync()
                    beforeRest()
                }
            }
        }
        job.invokeOnCompletion { onEnd() }
        return Parking(job)
    }

    /** Cancels the last job and begins [block] when it is really over, whatever happens to the new one meanwhile. */
    @OptIn(DelicateCoroutinesApi::class, ExperimentalCoroutinesApi::class)
    private fun follow(block: suspend CoroutineScope.() -> Unit): Job {
        val before = last
        before?.cancel()
        // Atomic: a job cancelled before its first step would not wait, and the one after it would not know.
        return scope.launch(start = CoroutineStart.ATOMIC) {
            withContext(NonCancellable) { before?.join() }
            ensureActive()
            block()
        }.also { last = it }
    }

    /**
     * One background cycle, as `SyncWorker` on Android. [onEnd] is called once, when nothing holds the database any more, also after
     * [BackgroundSync.cancel]; `true` — it brought changes or was cut short, so the widgets must be redrawn.
     */
    fun syncInBackground(onEnd: (Boolean) -> Unit): BackgroundSync {
        var redraw = true
        val job = scope.launch {
            // Reported by the status; the next cycle tries again.
            quietly {
                sync.load()
                sync.capture()
                val result = sync.syncOnce()
                redraw = result.received > 0 || !result.ok
            }
            quietly { beforeRest() }
        }
        job.invokeOnCompletion { onEnd(redraw) }
        return BackgroundSync(job)
    }

    /** Stops the work, waits for it and closes the database. */
    @Throws(Exception::class)
    suspend fun close() {
        scope.coroutineContext.job.cancelAndJoin()
        application.close()
    }

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    /** A failure of one work neither stops the others nor ends the process: it starts again in a minute. */
    private suspend fun keepRunning(block: suspend () -> Unit) {
        while (true) {
            try {
                return block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                delay(RESTART_AFTER)
            }
        }
    }

    private companion object {
        val RESTART_AFTER = 1.minutes
    }
}

/** A running [MonetaCore.syncInBackground]: iOS gives the background a limited time. */
class BackgroundSync internal constructor(private val job: Job) {
    fun cancel() = job.cancel()
}

/** A running [MonetaCore.park]. */
class Parking internal constructor(private val job: Job) {
    fun cancel() = job.cancel()
}

/** Every database keeps its own token: a demo one next to the real must not touch the token of the family. */
private fun tokenService(databaseDirectory: String?): String =
    listOfNotNull("app.moneta.sync", databaseDirectory?.trimEnd('/')?.substringAfterLast('/')).joinToString(".")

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
