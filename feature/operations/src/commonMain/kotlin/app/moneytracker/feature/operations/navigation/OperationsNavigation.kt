package app.moneytracker.feature.operations.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.OperationEditorRoute
import app.moneytracker.core.navigation.OperationsRoute
import app.moneytracker.feature.operations.entry.EntryRoute
import app.moneytracker.feature.operations.feed.FeedRoute

fun NavGraphBuilder.operationsGraph(navigator: Navigator) {
    composable<OperationsRoute> {
        FeedRoute(navigator)
    }
    composable<OperationEditorRoute> { entry ->
        EntryRoute(navigator, entry.toRoute<OperationEditorRoute>().operationId)
    }
}
