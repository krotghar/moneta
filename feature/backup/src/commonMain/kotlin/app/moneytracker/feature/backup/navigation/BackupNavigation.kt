package app.moneytracker.feature.backup.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import app.moneytracker.core.navigation.BackupRoute
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.SettingsRoute
import app.moneytracker.feature.backup.ui.BackupRouteScreen
import app.moneytracker.feature.backup.ui.FeatureTheme
import app.moneytracker.feature.backup.ui.SettingsScreen

fun NavGraphBuilder.backupGraph(navigator: Navigator) {
    composable<BackupRoute> { FeatureTheme { BackupRouteScreen(navigator) } }
    composable<SettingsRoute> { FeatureTheme { SettingsScreen(navigator) } }
}
