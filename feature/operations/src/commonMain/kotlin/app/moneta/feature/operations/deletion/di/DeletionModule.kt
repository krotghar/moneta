package app.moneta.feature.operations.deletion.di

import app.moneta.feature.operations.deletion.RepositoryOperationDeletion
import app.moneta.feature.operations.deletion.OperationDeletion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.Module
import org.koin.dsl.module

/** App-scoped: outlives the edit screen, so the snackbar of the shell can finish the deletion. */
internal val deletionModule: Module = module {
    single<OperationDeletion> { RepositoryOperationDeletion(get(), get(), CoroutineScope(SupervisorJob() + Dispatchers.Default)) }
}
