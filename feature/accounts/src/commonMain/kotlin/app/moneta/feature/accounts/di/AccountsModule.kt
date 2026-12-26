package app.moneta.feature.accounts.di

import app.moneta.core.model.account.AccountId
import app.moneta.feature.accounts.card.AccountCardViewModel
import app.moneta.feature.accounts.editor.AccountEditorViewModel
import app.moneta.feature.accounts.goals.AccountGoalsViewModel
import app.moneta.feature.accounts.list.AccountsViewModel
import app.moneta.feature.accounts.schedule.LoanScheduleViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val accountsModule: Module = module {
    includes(accountsWideModule)
    viewModel { AccountsViewModel(get(), get(), get(), get(), get(), get(), get(), getOrNull(), get()) }
    viewModel { (accountId: AccountId) -> AccountCardViewModel(accountId, get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    viewModel { AccountEditorViewModel(get(), get(), get(), get(), get()) }
    viewModel { (accountId: AccountId) -> AccountGoalsViewModel(accountId, get(), get(), get(), get(), get()) }
    viewModel { (accountId: AccountId) -> LoanScheduleViewModel(accountId, get(), get()) }
}
