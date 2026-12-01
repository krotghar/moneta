package app.moneytracker.feature.budget.di

import app.moneytracker.core.budget.BudgetService
import app.moneytracker.core.budget.ExpectedRecurringSource
import app.moneytracker.core.budget.NoExpectedRecurring
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.feature.budget.state.AllocateViewModel
import app.moneytracker.feature.budget.state.BudgetViewModel
import app.moneytracker.feature.budget.state.EnvelopeViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.YearMonth
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val budgetModule: Module = module {
    // Replaced by recurring operations (3.1).
    single<ExpectedRecurringSource> { NoExpectedRecurring }
    single {
        BudgetService(
            settings = get(),
            accounts = get(),
            categories = get(),
            operations = get(),
            budget = get(),
            rates = get(),
            expectedRecurring = get(),
            today = get(),
            computeDispatcher = Dispatchers.Default,
        )
    }
    viewModel { (month: YearMonth) -> BudgetViewModel(get(), get(), get(), get(), get(), get(), month) }
    viewModel { (month: YearMonth) -> AllocateViewModel(get(), get(), month) }
    viewModel { (categoryId: CategoryId, month: YearMonth) -> EnvelopeViewModel(get(), get(), get(), get(), get(), categoryId, month) }
}
