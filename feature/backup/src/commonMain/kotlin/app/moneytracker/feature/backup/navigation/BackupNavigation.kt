package app.moneytracker.feature.backup.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import app.moneytracker.core.navigation.BackupRoute
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.SettingsRoute
import app.moneytracker.feature.backup.ui.BackupRouteScreen
import app.moneytracker.feature.backup.ui.SettingsScreen

fun NavGraphBuilder.backupGraph(navigator: Navigator) {
    composable<BackupRoute> { BackupRouteScreen(navigator) }
    composable<SettingsRoute> { SettingsScreen(navigator) }
}
