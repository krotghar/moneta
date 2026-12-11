package app.moneta.feature.operations.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneta.core.navigation.DebtEntryRoute
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.UncategorizedRoute
import app.moneta.feature.operations.uncategorized.UncategorizedDestination
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.core.navigation.OperationsRoute
import app.moneta.core.navigation.RecurringFormRoute
import app.moneta.core.navigation.RecurringRoute
import app.moneta.feature.operations.entry.EntryRoute
import app.moneta.feature.operations.entry.EntryScreen
import app.moneta.feature.operations.entry.prefilledTarget
import app.moneta.feature.operations.entry.startAccount
import app.moneta.feature.operations.entry.startKind
import app.moneta.feature.operations.entry.startToAccount
import app.moneta.feature.operations.entry.RecurringPostRoute
import app.moneta.feature.operations.entry.debt.DebtEntryHost
import app.moneta.feature.operations.feed.FeedRoute
import app.moneta.feature.operations.recurring.RecurringFormRoute
import app.moneta.feature.operations.recurring.RecurringListRoute

fun NavGraphBuilder.operationsGraph(navigator: Navigator) {
    composable<OperationsRoute> {
        FeedRoute(navigator)
    }
    composable<OperationEditorRoute> { entry ->
        val route = entry.toRoute<OperationEditorRoute>()
        val recurringId = route.recurringId
        val prefilled = if (route.prefillAmountMinor != null) prefilledTarget(route) else null
        if (recurringId != null) {
            RecurringPostRoute(navigator, recurringId, route.occurrenceDate, route.editPlanned)
        } else if (prefilled != null) {
            EntryScreen(navigator, prefilled)
        } else {
            EntryRoute(navigator, route.operationId, startKind(route), startAccount(route), startToAccount(route))
        }
    }
    composable<DebtEntryRoute> { entry ->
        val route = entry.toRoute<DebtEntryRoute>()
        DebtEntryHost(navigator, route.payeeId, route.kind)
    }
    composable<UncategorizedRoute> {
        UncategorizedDestination(navigator)
    }
    composable<RecurringRoute> {
        RecurringListRoute(navigator)
    }
    composable<RecurringFormRoute> { entry ->
        RecurringFormRoute(navigator, entry.toRoute<RecurringFormRoute>())
    }
}
