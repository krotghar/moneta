package app.moneta.feature.operations.table

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.PlannerExpectedRecurring
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorDirectory
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.tag.TagId
import app.moneta.core.rates.di.ratesModule
import app.moneta.feature.operations.di.operationsModule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.util.Properties

private val AMD = CurrencyCode("AMD")
internal val standToday = LocalDate(2026, 12, 26)

/** The section with its real repositories and budget over a database in memory, all on one virtual clock. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class TableStand : AutoCloseable {
    val dispatcher = StandardTestDispatcher()
    val day = MutableStateFlow(standToday)
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@TableStand.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    /** Every [OperationRepository.change] and [OperationRepository.create] of the table fails, as when the database cannot be written. */
    var failWrites = false

    /** Every [OperationRepository.change] and [OperationRepository.create] of the table waits for it. */
    var writeGate: CompletableDeferred<Unit>? = null

    private val fixed = module {
        single { OperationEdits(Failing(get()), get(), get(), get(), get(), FailingRules(get()), get(), get(), get(), CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) }
        single<TodaySource> { TodaySource { day } }
        single { UndoHistory() }
        single {
            BudgetService(
                settings = get(), accounts = get(), categories = get(), operations = get(), budget = get(), rates = get(),
                expectedRecurring = PlannerExpectedRecurring(get(), get()), recurringPlanner = get(), today = get(),
                computeDispatcher = dispatcher,
            )
        }
        viewModel {
            OperationsTableViewModel(
                get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(),
                getOrNull() ?: AuthorDirectory.None, get(), dispatcher, get(),
            )
        }
    }

    /** [RecurringOperationRepository.post] fails once this many have gone through. */
    var postsBeforeFailure: Int? = null

    private inner class FailingRules(private val real: RecurringOperationRepository) : RecurringOperationRepository by real {
        override suspend fun post(
            id: RecurringOperationId,
            occurrenceDate: LocalDate,
            operation: OperationInput,
            ruleUpdate: RecurringOperationInput?,
        ): OperationId {
            val left = postsBeforeFailure
            check(left != 0) { "The disk is full" }
            postsBeforeFailure = left?.minus(1)
            return real.post(id, occurrenceDate, operation, ruleUpdate)
        }
    }

    private inner class Failing(private val real: OperationRepository) : OperationRepository by real {
        override suspend fun create(
            input: OperationInput,
            externalRef: ExternalRef?,
            originalPayee: String?,
            recurringOperationId: RecurringOperationId?,
        ): OperationId {
            writeGate?.await()
            check(!failWrites) { "The disk is full" }
            return real.create(input, externalRef, originalPayee, recurringOperationId)
        }

        override suspend fun change(ids: Set<OperationId>, putBack: Boolean, change: (Operation) -> OperationInput?): List<Operation> {
            writeGate?.await()
            check(!failWrites) { "The disk is full" }
            return real.change(ids, putBack, change)
        }
    }

    init {
        // Unconfined: the lifecycle asks `Main` for its thread and waits for the answer.
        Dispatchers.setMain(UnconfinedTestDispatcher(dispatcher.scheduler))
    }

    val application = koinApplication { modules(databaseModule(platform), ratesModule, operationsModule, fixed) }
    val koin = application.koin
    val operations: OperationRepository = koin.get()
    val undo: UndoHistory = koin.get()

    /** Not `runTest`: the tickers of the screen never let it become idle. */
    fun <T> run(block: suspend () -> T): T {
        val job = CoroutineScope(dispatcher).async { block() }
        while (!job.isCompleted) dispatcher.scheduler.runCurrent()
        return job.getCompleted()
    }

    suspend fun account(name: String, inBudget: Boolean = true, currency: CurrencyCode = AMD): AccountId = koin.get<AccountRepository>()
        .create(AccountInput(name, if (inBudget) AccountType.CARD else AccountType.DEPOSIT, currency, inBudget, false, 0, LocalDate(2026, 1, 1), null))

    suspend fun loan(name: String): AccountId = koin.get<AccountRepository>()
        .create(AccountInput(name, AccountType.LOAN, AMD, false, false, -1_000_000, LocalDate(2026, 1, 1), null))

    suspend fun category(name: String, kind: CategoryKind = CategoryKind.EXPENSE, parent: CategoryId? = null): CategoryId =
        koin.get<CategoryRepository>().create(CategoryInput(parent, name, kind, false, null, null))

    suspend fun payee(name: String): PayeeId = koin.get<PayeeRepository>().create(name)

    suspend fun startBudget() {
        koin.get<SettingsRepository>().setMainCurrency(AMD)
        koin.get<SettingsRepository>().setBudgetStartMonth(YearMonth(2026, 1))
    }

    suspend fun add(date: LocalDate, details: OperationDetails, comment: String? = null, tags: Set<TagId> = emptySet()): OperationId =
        operations.create(OperationInput(date, details, comment, tags))

    fun stored(id: OperationId): Operation? = run { operations.observeOperation(id).first() }

    fun all(): List<Operation> = run { operations.observeOperations().first() }

    override fun close() {
        application.close()
        Dispatchers.resetMain()
    }
}

internal fun december(day: Int) = LocalDate(2026, 12, day)
