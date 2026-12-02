package app.moneytracker.feature.analytics.di

import app.moneytracker.core.analytics.di.analyticsModule
import app.moneytracker.feature.analytics.state.AnalyticsSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.Module
import org.koin.dsl.module

/** The «Аналитика» tab; brings the domain `analyticsModule` (needs `databaseModule`). */
val analyticsFeatureModule: Module = module {
    includes(analyticsModule)
    single {
        AnalyticsSession(
            service = get(),
            accounts = get(),
            categories = get(),
            payees = get(),
            tags = get(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )
    }
}
