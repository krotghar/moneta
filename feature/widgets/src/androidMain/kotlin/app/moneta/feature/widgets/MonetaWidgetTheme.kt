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
import app.moneta.core.designsystem.theme.monetaColorScheme

private val MonetaWidgetColors = materialColorProviders(monetaColorScheme(false), monetaColorScheme(true))

/**
 * The one place where the widget palette is chosen: wallpaper colors (Material You) on Android 12+, the Moneta
 * palette below. The future app setting «Цвета: Как обои / moneta» (5.6) is wired in here.
 */
internal fun widgetColors(context: Context): ColorProviders =
    if (Build.VERSION.SDK_INT >= 31) DynamicThemeColorProviders else MonetaWidgetColors

/**
 * Status colors are fixed Moneta ones, whatever the palette of the other roles: [ok] is `budgetOk` (the scheme `primary`),
 * [okContainer]/[onOkContainer] its container pair, the error roles are the scheme ones. Light and dark values come from
 * the design system schemes, not from hex copies.
 */
internal object WidgetStatusColors {
    private val light = monetaColorScheme(false)
    private val dark = monetaColorScheme(true)

    val ok = dayNightColorProvider(day = light.primary, night = dark.primary)
    val okContainer = dayNightColorProvider(day = light.primaryContainer, night = dark.primaryContainer)
    val onOkContainer = dayNightColorProvider(day = light.onPrimaryContainer, night = dark.onPrimaryContainer)
    val error = dayNightColorProvider(day = light.error, night = dark.error)
    val errorContainer = dayNightColorProvider(day = light.errorContainer, night = dark.errorContainer)
    val onErrorContainer = dayNightColorProvider(day = light.onErrorContainer, night = dark.onErrorContainer)
}

@Composable
internal fun MonetaWidgetTheme(content: @Composable () -> Unit) {
    GlanceTheme(colors = widgetColors(LocalContext.current), content = content)
}

internal fun GlanceModifier.rounded(color: ColorProvider, radius: Dp, @DrawableRes shape: Int): GlanceModifier =
    if (Build.VERSION.SDK_INT >= 31) {
        background(color).cornerRadius(radius)
    } else {
        background(ImageProvider(shape), colorFilter = ColorFilter.tint(color))
    }
