package app.moneta.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember

@Composable
fun MonetaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val moneta = if (darkTheme) DarkColors else LightColors
    val dynamic = if (dynamicColor) rememberDynamicColorScheme(darkTheme) else null
    val scheme = remember(dynamic, darkTheme) { dynamic?.withMonetaFixedRoles(darkTheme) ?: moneta }
    val families = rememberFontFamilies()
    val extended = remember(scheme, darkTheme) { extendedColors(scheme, darkTheme) }
    val typography = remember(families) { typography(families.sans) }
    val amounts = remember(families) { amountTypography(families.sans) }
    CompositionLocalProvider(
        LocalExtendedColors provides extended,
        LocalAmountTypography provides amounts,
        LocalFontFamilies provides families,
    ) {
        MaterialTheme(colorScheme = scheme, typography = typography, shapes = M3Shapes, content = content)
    }
}

/** Shortcut to the theme: M3 roles, product roles and both type scales. */
object MonetaTheme {
    val colors: ColorScheme
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme

    val extendedColors: ExtendedColors
        @Composable @ReadOnlyComposable get() = LocalExtendedColors.current

    val typography: Typography
        @Composable @ReadOnlyComposable get() = MaterialTheme.typography

    val amountTypography: AmountTypography
        @Composable @ReadOnlyComposable get() = LocalAmountTypography.current
}
