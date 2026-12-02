package app.moneta.feature.imports.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import app.moneta.core.navigation.ImportRoute
import app.moneta.core.navigation.Navigator
import app.moneta.feature.imports.ui.ImportRouteScreen

fun NavGraphBuilder.importGraph(navigator: Navigator) {
    composable<ImportRoute> { ImportRouteScreen(navigator) }
}
