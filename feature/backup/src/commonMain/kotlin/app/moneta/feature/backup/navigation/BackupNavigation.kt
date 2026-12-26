package app.moneta.feature.backup.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.navigation.BackupRoute
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.SettingsRoute
import app.moneta.feature.backup.ui.BackupRouteScreen
import app.moneta.feature.backup.ui.SettingsScreen

/** [wideRoot] — what a wide window shows as the root of «Ещё» instead of the settings. */
fun NavGraphBuilder.backupGraph(navigator: Navigator, wideRoot: (@Composable () -> Unit)? = null) {
    composable<BackupRoute> { BackupRouteScreen(navigator) }
    composable<SettingsRoute> {
        if (isWideLayout() && wideRoot != null) wideRoot() else SettingsScreen(navigator)
    }
}
