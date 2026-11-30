package app.moneytracker.feature.backup.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.feature.backup.settings.ThemeMode
import app.moneytracker.feature.backup.settings.ThemePreference
import org.koin.compose.koinInject

/**
 * Wraps the feature screens in the design-system theme and applies the user's choice of
 * [ThemePreference] (system, light or dark).
 *
 * Remove after the merge of 2.1: the app root will take the same [ThemePreference.observe] flow.
 */
@Composable
internal fun FeatureTheme(content: @Composable () -> Unit) {
    val preference = koinInject<ThemePreference>()
    val mode by remember(preference) { preference.observe() }.collectAsState(preference.cached() ?: ThemeMode.System)
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    MoneyTrackerTheme(darkTheme = dark, content = content)
}
