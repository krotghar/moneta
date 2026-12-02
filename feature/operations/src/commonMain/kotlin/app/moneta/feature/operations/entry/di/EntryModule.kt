package app.moneta.feature.operations.entry.di

import app.moneta.core.model.operation.OperationId
import app.moneta.feature.operations.entry.EntryViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

internal val entryModule: Module = module {
    viewModel { (operationId: OperationId?) -> EntryViewModel(operationId, get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
}
