package app.moneta.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable

@Composable
internal expect fun rememberDynamicColorScheme(dark: Boolean): ColorScheme?

expect fun dynamicColorAvailable(): Boolean
