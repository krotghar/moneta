package app.moneta.feature.operations.recurring.di

import app.moneta.core.navigation.RecurringFormRoute
import app.moneta.feature.operations.recurring.RecurringFormViewModel
import app.moneta.feature.operations.recurring.RecurringListViewModel
import app.moneta.feature.operations.recurring.RuleEdits
import app.moneta.feature.operations.recurring.wide.MonthlyLoadViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val recurringModule: Module = module {
    single { RuleEdits(get(), get()) }
    viewModel { MonthlyLoadViewModel(get(), get(), get(), get(), get(), get(), get()) }
    viewModel { RecurringListViewModel(get(), get(), get(), get(), get()) }
    viewModel { (route: RecurringFormRoute) -> RecurringFormViewModel(route, get(), get(), get(), get(), get(), get(), get(), get(), get()) }
}
