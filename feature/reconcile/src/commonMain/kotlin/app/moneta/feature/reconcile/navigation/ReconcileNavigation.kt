package app.moneta.feature.reconcile.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.ReconcileRoute
import app.moneta.feature.reconcile.ui.ReconcileRouteScreen

fun NavGraphBuilder.reconcileGraph(navigator: Navigator) {
    composable<ReconcileRoute> { entry ->
        ReconcileRouteScreen(navigator, entry.toRoute<ReconcileRoute>().accountId)
    }
}
