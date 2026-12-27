package app.moneta.feature.reconcile.di

import app.moneta.feature.reconcile.logic.ReconcileArgs
import app.moneta.feature.reconcile.logic.ReconcileEdits
import app.moneta.feature.reconcile.logic.ReconcileMemory
import app.moneta.feature.reconcile.logic.ReconcileViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val reconcileModule: Module = module {
    single { ReconcileMemory() }
    single { ReconcileEdits(get(), get(), get(), get(), get(), CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) }
    viewModel { (args: ReconcileArgs) ->
        val kept = get<ReconcileMemory>().sessionOf(args.accountId, args.wide)
        ReconcileViewModel(args.accountId, get(), get(), get(), get(), get(), get(), kept = kept)
    }
}
