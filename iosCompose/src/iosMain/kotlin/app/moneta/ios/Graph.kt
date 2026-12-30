package app.moneta.ios

import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.common.JoinLinkInbox
import app.moneta.feature.accounts.di.accountsModule
import app.moneta.feature.analytics.di.analyticsFeatureModule
import app.moneta.feature.backup.di.backupModule
import app.moneta.feature.budget.di.budgetModule
import app.moneta.feature.categories.di.categoriesModule
import app.moneta.feature.currency.di.currencyModule
import app.moneta.feature.debts.di.debtsModule
import app.moneta.feature.operations.di.operationsModule
import app.moneta.feature.sync.di.syncFeatureModule
import org.koin.core.module.Module
import org.koin.dsl.module

/** The sections over the graph of [MonetaCore], as `startAppKoin` of the other platforms. */
internal fun sectionModules(): List<Module> = listOf(
    module {
        single { UndoHistory() }
        single { JoinLinkInbox() }
    },
    operationsModule, accountsModule, debtsModule, budgetModule, analyticsFeatureModule, categoriesModule, currencyModule, syncFeatureModule, backupModule,
)
