package app.moneta.feature.accounts.di

import app.moneta.core.model.account.AccountId
import app.moneta.feature.accounts.card.AccountCardViewModel
import app.moneta.feature.accounts.editor.AccountEditorViewModel
import app.moneta.feature.accounts.list.AccountsViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val accountsModule: Module = module {
    viewModel { AccountsViewModel(get(), get(), get(), get(), get(), get(), get()) }
    viewModel { (accountId: AccountId) -> AccountCardViewModel(accountId, get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    viewModel { AccountEditorViewModel(get(), get(), get()) }
}
