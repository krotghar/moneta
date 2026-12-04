package app.moneta.feature.reconcile.di

import app.moneta.feature.reconcile.logic.ReconcileArgs
import app.moneta.feature.reconcile.logic.ReconcileViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val reconcileModule: Module = module {
    viewModel { (args: ReconcileArgs) -> ReconcileViewModel(args.accountId, get(), get(), get(), get(), get()) }
}
