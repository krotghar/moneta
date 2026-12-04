package app.moneta.feature.widgets

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.color.ColorProviders
import androidx.glance.color.ColorProvider as dayNightColorProvider
import androidx.glance.color.DynamicThemeColorProviders
import androidx.glance.material3.ColorProviders as materialColorProviders
import androidx.glance.unit.ColorProvider
import androidx.annotation.DrawableRes
import app.moneta.core.designsystem.theme.dynamicColorAvailable
import app.moneta.core.designsystem.theme.monetaColorScheme
import app.moneta.core.designsystem.theme.monetaExtendedColors
import app.moneta.feature.backup.platform.AndroidBackupPlatform
import app.moneta.feature.backup.settings.ColorSource
import app.moneta.feature.backup.settings.FileColorSourcePreference

private val MonetaWidgetColors = materialColorProviders(monetaColorScheme(false), monetaColorScheme(true))

/** Whether the widgets take wallpaper colors (Material You): Android 12+ and the app setting «Цвета» is «Как обои». */
internal fun widgetDynamicColor(context: Context): Boolean =
    dynamicColorAvailable() && FileColorSourcePreference.readStored(AndroidBackupPlatform(context)) == ColorSource.Wallpaper

/**
 * The one place where the widget palette is chosen: wallpaper colors or the Moneta palette. The file is tiny, reading
 * it in the Glance composition is fine.
 */
internal fun widgetColors(context: Context): ColorProviders =
    if (widgetDynamicColor(context)) DynamicThemeColorProviders else MonetaWidgetColors

/**
 * Status colors are fixed Moneta ones, whatever the palette of the other roles: [ok] is the fixed `budgetOk` token,
 * [okContainer]/[onOkContainer] its container pair, the error roles are the scheme ones. Light and dark values come from
 * the design system, not from hex copies.
 */
internal object WidgetStatusColors {
    private val light = monetaColorScheme(false)
    private val dark = monetaColorScheme(true)
    private val lightExtended = monetaExtendedColors(false)
    private val darkExtended = monetaExtendedColors(true)

    val ok = dayNightColorProvider(day = lightExtended.budgetOk, night = darkExtended.budgetOk)
    val okContainer = dayNightColorProvider(day = lightExtended.budgetOkContainer, night = darkExtended.budgetOkContainer)
    val onOkContainer = dayNightColorProvider(day = lightExtended.onBudgetOkContainer, night = darkExtended.onBudgetOkContainer)
    val error = dayNightColorProvider(day = light.error, night = dark.error)
    val errorContainer = dayNightColorProvider(day = light.errorContainer, night = dark.errorContainer)
    val onErrorContainer = dayNightColorProvider(day = light.onErrorContainer, night = dark.onErrorContainer)
}

@Composable
internal fun MonetaWidgetTheme(colors: ColorProviders = widgetColors(LocalContext.current), content: @Composable () -> Unit) {
    GlanceTheme(colors = colors, content = content)
}

internal fun GlanceModifier.rounded(color: ColorProvider, radius: Dp, @DrawableRes shape: Int): GlanceModifier =
    if (Build.VERSION.SDK_INT >= 31) {
        background(color).cornerRadius(radius)
    } else {
        background(ImageProvider(shape), colorFilter = ColorFilter.tint(color))
    }
