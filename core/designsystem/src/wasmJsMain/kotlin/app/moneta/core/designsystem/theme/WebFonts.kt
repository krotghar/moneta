package app.moneta.core.designsystem.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import app.moneta.core.designsystem.resources.Res
import app.moneta.core.designsystem.resources.material_symbols_rounded
import app.moneta.core.designsystem.resources.material_symbols_rounded_filled
import app.moneta.core.designsystem.resources.noto_sans_armenian_medium
import app.moneta.core.designsystem.resources.noto_sans_armenian_regular
import app.moneta.core.designsystem.resources.noto_sans_armenian_semibold
import app.moneta.core.designsystem.resources.onest_bold
import app.moneta.core.designsystem.resources.onest_medium
import app.moneta.core.designsystem.resources.onest_regular
import app.moneta.core.designsystem.resources.onest_semibold
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.preloadFont

/**
 * The browser loads fonts over the network: true once the theme's text fonts and the icon fonts are all here, so the
 * first frame has neither fallback letters nor empty icons.
 */
@OptIn(ExperimentalResourceApi::class)
@Composable
fun rememberFontsLoaded(): Boolean {
    val fonts = listOf(
        preloadFont(Res.font.onest_regular, FontWeight.Normal),
        preloadFont(Res.font.onest_medium, FontWeight.Medium),
        preloadFont(Res.font.onest_semibold, FontWeight.SemiBold),
        preloadFont(Res.font.onest_bold, FontWeight.Bold),
        preloadFont(Res.font.noto_sans_armenian_regular, FontWeight.Normal),
        preloadFont(Res.font.noto_sans_armenian_medium, FontWeight.Medium),
        preloadFont(Res.font.noto_sans_armenian_semibold, FontWeight.SemiBold),
        preloadFont(Res.font.material_symbols_rounded),
        preloadFont(Res.font.material_symbols_rounded_filled),
    )
    return fonts.all { it.value != null }
}
