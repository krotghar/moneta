package app.moneta.feature.operations.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.core.navigation.OperationsRoute
import app.moneta.feature.operations.entry.EntryRoute
import app.moneta.feature.operations.feed.FeedRoute

fun NavGraphBuilder.operationsGraph(navigator: Navigator) {
    composable<OperationsRoute> {
        FeedRoute(navigator)
    }
    composable<OperationEditorRoute> { entry ->
        EntryRoute(navigator, entry.toRoute<OperationEditorRoute>().operationId)
    }
}
