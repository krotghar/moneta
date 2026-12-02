package app.moneta.feature.backup.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import app.moneta.core.navigation.BackupRoute
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.SettingsRoute
import app.moneta.feature.backup.ui.BackupRouteScreen
import app.moneta.feature.backup.ui.SettingsScreen

fun NavGraphBuilder.backupGraph(navigator: Navigator) {
    composable<BackupRoute> { BackupRouteScreen(navigator) }
    composable<SettingsRoute> { SettingsScreen(navigator) }
}
