package app.moneta.feature.budget.di

import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.ExpectedRecurringSource
import app.moneta.core.budget.PlannerExpectedRecurring
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.EnvelopeRelease
import app.moneta.feature.budget.state.AllocateViewModel
import app.moneta.feature.budget.state.BudgetTableViewModel
import app.moneta.feature.budget.state.BudgetViewModel
import app.moneta.feature.budget.state.EnvelopeViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.YearMonth
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.bind
import org.koin.dsl.module

val budgetModule: Module = module {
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
    viewModel { (month: YearMonth) -> BudgetViewModel(get(), get(), get(), get(), get(), get(), get(), month, treeNotice = get()) }
    viewModel { (month: YearMonth) -> AllocateViewModel(get(), get(), month) }
    viewModel { BudgetTableViewModel(get(), get(), getOrNull() ?: UndoHistory()) }
    viewModel { (categoryId: CategoryId, month: YearMonth) -> EnvelopeViewModel(get(), get(), get(), get(), get(), get(), categoryId, month) }
}
