package app.moneta.ios

import app.moneta.core.analytics.di.newAnalyticsModule
import app.moneta.core.database.IosDatabasePlatform
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.rates.di.newRatesModule
import app.moneta.feature.accounts.di.accountsModule
import app.moneta.feature.analytics.di.analyticsFeatureModule
import app.moneta.feature.budget.di.budgetModule
import app.moneta.feature.categories.di.categoriesModule
import app.moneta.feature.currency.di.currencyModule
import app.moneta.feature.debts.di.debtsModule
import app.moneta.feature.operations.di.operationsModule
import app.moneta.feature.sync.di.syncFeatureModule
import app.moneta.sync.client.di.newSyncModule
import org.koin.core.module.Module
import org.koin.dsl.module

/** The graph of the app, as `startAppKoin` of the other platforms: the shared code first, then every section. */
internal fun appModules(): List<Module> = listOf(
    databaseModule(IosDatabasePlatform()), newRatesModule(), newAnalyticsModule(), newSyncModule(),
    module { single { UndoHistory() } },
    operationsModule, accountsModule, debtsModule, budgetModule, analyticsFeatureModule, categoriesModule, currencyModule, syncFeatureModule,
)
