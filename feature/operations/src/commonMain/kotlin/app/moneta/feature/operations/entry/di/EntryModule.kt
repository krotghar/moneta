package app.moneta.feature.operations.entry.di

import app.moneta.core.model.common.AuthorDirectory
import app.moneta.feature.operations.table.FormJournal
import app.moneta.feature.operations.entry.debt.DebtEntryViewModel
import app.moneta.feature.operations.entry.EntryViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

internal val entryModule: Module = module {
    viewModel { parameters ->
        val journal = parameters.getOrNull<FormJournal>()
        DebtEntryViewModel(parameters.get(), journal?.operations ?: get(), journal?.recurring ?: get(), get(), get(), get(), get(), journal?.deletion ?: get(), get(), get(), getOrNull())
    }
    viewModel { parameters ->
        val journal = parameters.getOrNull<FormJournal>()
        EntryViewModel(
            parameters.get(), journal?.operations ?: get(), journal?.recurring ?: get(), get(), get(), get(), get(), get(), get(),
            journal?.deletion ?: get(), get(), get(),
            getOrNull() ?: AuthorDirectory.None, get(), get(), journal?.goals ?: getOrNull(),
        )
    }
}
