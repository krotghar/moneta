package app.moneta.feature.sync.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.SyncRoute
import app.moneta.feature.sync.ui.SyncScreen

fun NavGraphBuilder.syncGraph(navigator: Navigator) {
    composable<SyncRoute> { SyncScreen(onBack = navigator::navigateBack) }
}
