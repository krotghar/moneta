package app.moneta.core.analytics.di

import app.moneta.core.analytics.AnalyticsService
import kotlinx.coroutines.Dispatchers
import org.koin.core.module.Module
import org.koin.dsl.module

/** Needs `databaseModule` (the repositories and `TodaySource`). */
val analyticsModule: Module = newAnalyticsModule()

/** A new [Module] on each call: Koin keeps a singleton inside its module, so graphs living side by side need their own. */
fun newAnalyticsModule(): Module = module {
    single {
        AnalyticsService(
            settings = get(),
            accounts = get(),
            categories = get(),
            operations = get(),
            budget = get(),
            recurring = get(),
            hidden = get(),
            rates = get(),
            today = get(),
            computeDispatcher = Dispatchers.Default,
        )
    }
}
