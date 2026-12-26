package app.moneta.feature.accounts.di

import app.moneta.core.model.account.AccountId
import app.moneta.feature.accounts.card.AccountBalanceViewModel
import app.moneta.feature.accounts.list.AccountsTableViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** The view models that only the wide «Счета» has. */
internal val accountsWideModule: Module = module {
    viewModel { AccountsTableViewModel(get(), get(), get()) }
    viewModel { (accountId: AccountId) -> AccountBalanceViewModel(accountId, get(), get(), get()) }
}
