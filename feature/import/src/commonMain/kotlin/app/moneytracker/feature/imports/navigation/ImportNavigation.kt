package app.moneytracker.feature.imports.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import app.moneytracker.core.navigation.ImportRoute
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.feature.imports.ui.ImportRouteScreen

fun NavGraphBuilder.importGraph(navigator: Navigator) {
    composable<ImportRoute> { ImportRouteScreen(navigator) }
}
