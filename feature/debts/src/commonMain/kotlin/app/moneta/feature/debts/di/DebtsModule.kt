package app.moneta.feature.debts.di

import app.moneta.core.model.payee.PayeeId
import app.moneta.feature.debts.list.DebtsViewModel
import app.moneta.feature.debts.person.DebtPersonViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val debtsModule: Module = module {
    viewModel { DebtsViewModel(get(), get(), get(), get(), get(), get()) }
    viewModel { (payeeId: PayeeId) -> DebtPersonViewModel(payeeId, get(), get(), get(), get(), get()) }
}
