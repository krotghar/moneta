package app.moneta.feature.operations.table.di

import app.moneta.core.model.common.AuthorDirectory
import app.moneta.feature.operations.table.OperationEdits
import app.moneta.feature.operations.table.OperationsTableViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

internal val tableModule: Module = module {
    single { OperationEdits(get(), get(), get(), get(), get(), get(), get(), get(), get(), CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) }
    viewModel {
        OperationsTableViewModel(
            get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(),
            getOrNull() ?: AuthorDirectory.None, get(), Dispatchers.Default, get(),
        )
    }
}
