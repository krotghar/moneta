package app.moneta.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable

actual fun dynamicColorAvailable(): Boolean = false

@Composable
internal actual fun rememberDynamicColorScheme(dark: Boolean): ColorScheme? = null
