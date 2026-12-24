package app.moneta.connector.replica

import app.moneta.connector.budget.newBudgetToolsModule
import app.moneta.connector.operations.newOperationsModule
import app.moneta.connector.recurring.newRecurringModule
import app.moneta.connector.tool.RequestIdGenerator
import app.moneta.core.analytics.di.newAnalyticsModule
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.ExpectedRecurringSource
import app.moneta.core.budget.PlannerExpectedRecurring
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.databaseModule
import app.moneta.core.model.common.EnvelopeRelease
import app.moneta.core.model.common.IdGenerator
import app.moneta.core.rates.di.newRatesModule
import kotlinx.coroutines.Dispatchers
import org.koin.core.KoinApplication
import org.koin.core.module.Module
import org.koin.dsl.bind
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.time.Clock

/**
 * Свой граф репозиториев и сервисов приложения на каждую реплику. Только новые экземпляры модулей: Koin хранит
 * синглтон внутри самого `Module`, и общий `val`-модуль отдал бы одной семье сервис с базой другой.
 */
internal fun replicaGraph(platform: DatabasePlatform, clock: Clock, ids: RequestIdGenerator): KoinApplication = koinApplication {
    modules(
        databaseModule(platform), newRatesModule(), newAnalyticsModule(), connectorModule(clock, ids),
        newOperationsModule(), newBudgetToolsModule(), newRecurringModule(),
    )
}

private fun connectorModule(clock: Clock, ids: RequestIdGenerator): Module = module {
    single<Clock> { clock }
    single<IdGenerator> { ids }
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
