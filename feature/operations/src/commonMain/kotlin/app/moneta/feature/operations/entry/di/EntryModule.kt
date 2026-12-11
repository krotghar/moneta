package app.moneta.feature.operations.entry.di

import app.moneta.core.model.common.AuthorDirectory
import app.moneta.feature.operations.entry.EntryTarget
import app.moneta.feature.operations.entry.debt.DebtEntryTarget
import app.moneta.feature.operations.entry.debt.DebtEntryViewModel
import app.moneta.feature.operations.entry.EntryViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

internal val entryModule: Module = module {
    viewModel { (target: DebtEntryTarget) -> DebtEntryViewModel(target, get(), get(), get(), get(), get(), get(), get(), get()) }
    viewModel { (target: EntryTarget) -> EntryViewModel(target, get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), getOrNull() ?: AuthorDirectory.None, get(), get(), getOrNull()) }
}
