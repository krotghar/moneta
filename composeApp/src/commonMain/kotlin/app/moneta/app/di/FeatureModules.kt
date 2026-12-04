package app.moneta.app.di

import app.moneta.feature.accounts.di.accountsModule
import app.moneta.feature.analytics.di.analyticsFeatureModule
import app.moneta.feature.backup.di.backupModule
import app.moneta.feature.budget.di.budgetModule
import app.moneta.feature.categories.di.categoriesModule
import app.moneta.feature.currency.di.currencyModule
import app.moneta.feature.debts.di.debtsModule
import app.moneta.feature.imports.di.importModule
import app.moneta.feature.operations.di.operationsModule
import app.moneta.feature.reconcile.di.reconcileModule
import app.moneta.feature.sync.di.syncFeatureModule
import app.moneta.feature.update.di.updateModule
import org.koin.core.module.Module

internal val featureModules: List<Module> = listOf(
    operationsModule,
    accountsModule,
    debtsModule,
    categoriesModule,
    currencyModule,
    budgetModule,
    analyticsFeatureModule,
    importModule,
    reconcileModule,
    backupModule,
    syncFeatureModule,
    updateModule,
)
