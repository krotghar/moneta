package app.moneta.app.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import app.moneta.app.home.HomeScreen
import app.moneta.app.more.MoreHost
import app.moneta.app.platformDestinations
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.navigation.HomeRoute
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.core.navigation.Route
import app.moneta.feature.accounts.navigation.AccountsSlots
import app.moneta.feature.accounts.navigation.accountsGraph
import app.moneta.feature.analytics.navigation.analyticsGraph
import app.moneta.feature.backup.navigation.backupGraph
import app.moneta.feature.budget.navigation.budgetGraph
import app.moneta.feature.categories.navigation.categoriesGraph
import app.moneta.feature.currency.navigation.currencyGraph
import app.moneta.feature.debts.navigation.debtsGraph
import app.moneta.feature.debts.person.DebtPersonCard
import app.moneta.feature.operations.entry.debt.DebtEntryCard
import app.moneta.feature.operations.navigation.operationsGraph
import app.moneta.feature.operations.table.OperationEditorCard
import app.moneta.feature.reconcile.navigation.reconcileGraph
import app.moneta.feature.sync.navigation.syncGraph
import kotlinx.datetime.YearMonth

@Composable
internal fun AppNavHost(
    navController: NavHostController,
    navigator: Navigator,
    startDestination: Route,
    openAccount: (AccountId) -> Unit = {},
    openCategory: (CategoryId, YearMonth) -> Unit = { _, _ -> },
) {
    NavHost(navController = navController, startDestination = startDestination) {
        appDestinations(navigator, openAccount, openCategory)
    }
}

/**
 * [openAccount] and [openCategory] show the operations of an account, or of a category in a month, in «Операции»: a move
 * between sections, which the shell makes.
 */
internal fun NavGraphBuilder.appDestinations(
    navigator: Navigator,
    openAccount: (AccountId) -> Unit = {},
    openCategory: (CategoryId, YearMonth) -> Unit = { _, _ -> },
) {
    composable<HomeRoute> { HomeScreen(navigator) }
    operationsGraph(navigator)
    accountsGraph(navigator, accountsSlots(navigator, openAccount))
    debtsGraph(navigator)
    categoriesGraph(navigator)
    currencyGraph(navigator)
    budgetGraph(navigator, openCategory)
    analyticsGraph(navigator) { operationId, onClose -> OperationEditorCard(navigator, operationId, onClose) }
    reconcileGraph(navigator)
    backupGraph(navigator) { MoreHost(navigator) }
    syncGraph(navigator)
    platformDestinations(navigator)
}

/** What «Счета» shows of the debts: feature modules do not know each other. */
internal fun accountsSlots(navigator: Navigator, openOperations: (AccountId) -> Unit) = AccountsSlots(
    person = { payeeId, onClose, onGone, onDebt ->
        DebtPersonCard(
            payeeId,
            onClose = onClose,
            onGone = onGone,
            onDebt = onDebt,
            onOpenOperation = { navigator.navigateTo(OperationEditorRoute(it.value.toString())) },
        )
    },
    debt = { payeeId, kind, onClose, onSaved -> DebtEntryCard(payeeId, kind, onClose, onSaved) },
    openOperations = openOperations,
)
