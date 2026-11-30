package app.moneytracker.feature.backup.ui

import androidx.compose.runtime.Composable
import app.moneytracker.feature.backup.settings.ThemeMode

@Composable
internal fun ThemeSheet(selected: ThemeMode, onSelect: (ThemeMode) -> Unit, onDismiss: () -> Unit) {
    OptionSheet(
        title = "Тема",
        hint = null,
        options = listOf(
            ThemeMode.System to "Системная",
            ThemeMode.Light to "Светлая",
            ThemeMode.Dark to "Тёмная",
        ),
        selected = selected,
        onSelect = onSelect,
        onDismiss = onDismiss,
    )
}
