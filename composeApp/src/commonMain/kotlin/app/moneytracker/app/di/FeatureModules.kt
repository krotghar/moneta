package app.moneytracker.app.di

import app.moneytracker.feature.accounts.di.accountsModule
import app.moneytracker.feature.analytics.di.analyticsFeatureModule
import app.moneytracker.feature.backup.di.backupModule
import app.moneytracker.feature.budget.di.budgetModule
import app.moneytracker.feature.categories.di.categoriesModule
import app.moneytracker.feature.currency.di.currencyModule
import app.moneytracker.feature.imports.di.importModule
import app.moneytracker.feature.operations.di.operationsModule
import org.koin.core.module.Module

internal val featureModules: List<Module> = listOf(
    operationsModule,
    accountsModule,
    categoriesModule,
    currencyModule,
    budgetModule,
    analyticsFeatureModule,
    importModule,
    backupModule,
)
