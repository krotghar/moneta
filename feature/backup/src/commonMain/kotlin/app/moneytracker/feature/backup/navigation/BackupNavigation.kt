package app.moneytracker.feature.backup.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.BackupRoute
import app.moneytracker.core.navigation.SettingsRoute
import app.moneytracker.feature.backup.stub.BackupStubScreen

fun NavGraphBuilder.backupGraph(navigator: Navigator) {
    composable<BackupRoute> {
        BackupStubScreen(
            title = "Бэкап",
            details = "BackupRoute",
            actions = emptyList(),
            onBack = navigator::navigateBack,
        )
    }
    composable<SettingsRoute> {
        BackupStubScreen(
            title = "Настройки",
            details = "SettingsRoute",
            actions = listOf(
                "Бэкап" to { navigator.navigateTo(BackupRoute) },
            ),
            onBack = navigator::navigateBack,
        )
    }
}
