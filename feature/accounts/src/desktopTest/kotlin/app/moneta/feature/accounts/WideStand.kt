package app.moneta.feature.accounts

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.rates.di.ratesModule
import app.moneta.feature.accounts.di.accountsModule
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.util.Properties
import kotlin.time.Clock
import kotlin.time.Instant

internal val standToday = LocalDate(2026, 12, 26)

internal fun december(day: Int) = LocalDate(2026, 12, day)

/** The module with its real repositories over a database in memory, all on one virtual clock. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class WideStand : AutoCloseable {
    val dispatcher = StandardTestDispatcher()
    val day = MutableStateFlow(standToday)
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@WideStand.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private var millis = 1_795_000_000_000L
    private val fixed = module {
        single<TodaySource> { TodaySource { day } }
        single<Clock> {
            object : Clock {
                override fun now(): Instant = Instant.fromEpochMilliseconds(millis++)
            }
        }
        single { UndoHistory() }
    }

    init {
        // Unconfined: the lifecycle asks `Main` for its thread and waits for the answer.
        Dispatchers.setMain(UnconfinedTestDispatcher(dispatcher.scheduler))
    }

    val application = koinApplication { modules(databaseModule(platform), ratesModule, accountsModule, fixed) }
    val koin = application.koin
    val accounts: AccountRepository = koin.get()
    val operations: OperationRepository = koin.get()

    /** Not `runTest`: the tickers of a screen never let it become idle. */
    fun <T> run(block: suspend () -> T): T {
        val job = CoroutineScope(dispatcher).async { block() }
        while (!job.isCompleted) {
            dispatcher.scheduler.advanceTimeBy(1)
            dispatcher.scheduler.runCurrent()
        }
        return job.getCompleted()
    }

    suspend fun account(
        name: String,
        start: Long = 0,
        currency: String = "AMD",
        type: AccountType = AccountType.CARD,
        opened: LocalDate = LocalDate(2026, 1, 1),
    ): AccountId = accounts.create(AccountInput(name, type, CurrencyCode(currency), true, false, start, opened, null))

    suspend fun add(date: LocalDate, details: OperationDetails): OperationId =
        operations.create(OperationInput(date, details, null, emptySet()))

    suspend fun balance(id: AccountId, asOf: LocalDate): Money =
        accounts.observeBalances(asOf).first().first { it.accountId == id }.balance

    override fun close() {
        application.close()
        Dispatchers.resetMain()
    }
}
