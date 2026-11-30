package app.moneytracker.feature.backup.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.feature.backup.settings.BackupViewModel
import org.koin.compose.viewmodel.koinViewModel

/** `BackupRoute`: the backup card on its own screen with a back arrow. */
@Composable
internal fun BackupRouteScreen(navigator: Navigator) {
    val backup = koinViewModel<BackupViewModel>()
    BackupContent(onBack = navigator::navigateBack, backupSection = { BackupSection(backup) })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BackupContent(onBack: () -> Unit, backupSection: @Composable () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    Scaffold(
        containerColor = colors.surface,
        topBar = {
            TopAppBar(
                title = { Text("Резервная копия", style = MoneyTrackerTheme.typography.headlineSmall) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        MtIcon("arrow_back", contentDescription = "Назад", tint = colors.onSurface)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surface),
            )
        },
    ) { inner ->
        Column(Modifier.padding(inner).verticalScroll(rememberScrollState()).padding(bottom = Spacing.space4)) {
            backupSection()
        }
    }
}
